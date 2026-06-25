package net.darkblade.deluxelib.client.model;

import com.mojang.blaze3d.vertex.PoseStack;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.NonNull;
import lombok.Setter;
import lombok.experimental.Accessors;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import net.minecraft.client.model.HierarchicalModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.darkblade.deluxelib.client.render.RenderUtil;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

@Slf4j
@OnlyIn(Dist.CLIENT)
@Getter
@Setter
@Accessors(chain = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class LegsIKAdapter<T extends LivingEntity, M extends HierarchicalModel<T>> {
    public static boolean DEBUG = false;
    public static final float SMOOTHING_RATE = 8.0f;
    public static final int MAX_RAYCAST_DEPTH = 16;
    private static final float GROUND_DELTA_EPSILON = 0.001F;
    float smoothingRate = SMOOTHING_RATE;
    float raycastYOffset = 1.0F;
    float modelScale = ModelUtils.MODEL_SCALE;
    int maxRaycastDepth = MAX_RAYCAST_DEPTH;
    float lastExpectedGroundY = 0.0F;
    boolean firstUpdate = true;
    long lastNanos = -1L;
    final List<LegData> legs = new ArrayList<>();
    final org.joml.Vector3f bodyOffset = new org.joml.Vector3f();

    public @NotNull LegsIKAdapter<T, M> registerLeg(@NonNull List<ModelPart> chain, @NonNull ModelPart leg, float weight) {
        boolean copy = this.legs.stream().anyMatch(legData -> legData.getLegPart() == leg);
        if (!copy) {
            this.legs.add(new LegData(chain, leg, weight));
            if (DEBUG) {
                log.info("Registered leg with chain size: {}, weight: {}", chain.size(), weight);
            }
        }
        if (copy && DEBUG) {
            log.warn("Attempted to register duplicate leg: {}", leg);
        }
        return this;
    }

    private float deltaSeconds() {
        long now = System.nanoTime();
        if (this.lastNanos < 0) { this.lastNanos = now; return 0.0f; }
        float dt = (now - this.lastNanos) / 1_000_000_000.0f;
        this.lastNanos = now;
        return Mth.clamp(dt, 0.0f, 0.1f);
    }

    public void update(@NonNull T entity, @NonNull M model, @NonNull PositionProvider<T> provider, float partialTick) {
        Level level = entity.level();
        float alpha = 1.0f - (float) Math.exp(-this.smoothingRate * this.deltaSeconds());
        if (!this.legs.isEmpty()) {
            final float lerpedPos = (float) RenderUtil.getInterpolatedPosition(entity, partialTick).y;
            if (!this.firstUpdate) {
                float groundDeltaY = lerpedPos - this.lastExpectedGroundY;
                if (Math.abs(groundDeltaY) > GROUND_DELTA_EPSILON) {
                    this.bodyOffset.y = this.bodyOffset.y - groundDeltaY;
                    for (LegData leg : this.legs) {
                        leg.setCurrentYOffset(leg.getCurrentYOffset() - groundDeltaY);
                    }
                }
            }
            this.firstUpdate = false;
            this.lastExpectedGroundY = lerpedPos;
            final float yawRad = (float) Math.toRadians(Mth.rotLerp(partialTick, entity.yBodyRotO, entity.yBodyRot));
            final float cos = Mth.cos(yawRad);
            final float sin = Mth.sin(yawRad);
            LegMetrics metrics = this.legs.stream().map(leg -> {
                Vec3 pos = provider.getWorldPosition(entity, partialTick, leg.getPartsChain());
                LegMetrics localNode = new LegMetrics(0.0F, 0.0F);
                if (pos != null) {
                    Footprint footprint = this.calculateFootprint(leg.getLegPart());
                    List<Vec3> samplePoints = new ArrayList<>();
                    samplePoints.add(pos);
                    samplePoints.add(new Vec3(pos.x + (footprint.getMinX() / this.modelScale) * cos - (footprint.getMinZ() / this.modelScale) * sin, pos.y, pos.z + (footprint.getMinX() / this.modelScale) * sin + (footprint.getMinZ() / this.modelScale) * cos));
                    samplePoints.add(new Vec3(pos.x + (footprint.getMaxX() / this.modelScale) * cos - (footprint.getMinZ() / this.modelScale) * sin, pos.y, pos.z + (footprint.getMaxX() / this.modelScale) * sin + (footprint.getMinZ() / this.modelScale) * cos));
                    samplePoints.add(new Vec3(pos.x + (footprint.getMinX() / this.modelScale) * cos - (footprint.getMaxZ() / this.modelScale) * sin, pos.y, pos.z + (footprint.getMinX() / this.modelScale) * sin + (footprint.getMaxZ() / this.modelScale) * cos));
                    samplePoints.add(new Vec3(pos.x + (footprint.getMaxX() / this.modelScale) * cos - (footprint.getMaxZ() / this.modelScale) * sin, pos.y, pos.z + (footprint.getMaxX() / this.modelScale) * sin + (footprint.getMaxZ() / this.modelScale) * cos));
                    float maxActualGroundY = samplePoints.stream().map(point -> this.getGround(level, point, lerpedPos)).reduce(lerpedPos, Math::max);
                    float smoothedOffset = Mth.lerp(alpha, leg.getCurrentYOffset(), maxActualGroundY - lerpedPos);
                    leg.setCurrentYOffset(smoothedOffset);
                    localNode = new LegMetrics(smoothedOffset * leg.getWeight(), leg.getWeight());
                }
                return localNode;
            }).reduce(new LegMetrics(0.0F, 0.0F), LegMetrics::combine);
            if (metrics.getWeight() > 0.0F) {
                this.bodyOffset.y = Mth.lerp(alpha, this.bodyOffset.y, metrics.getOffset() / metrics.getWeight());
                this.applyPositionFix(model);
            }
        }
    }

    private void applyPositionFix(@NotNull M model) {
        model.root().y = model.root().y - this.bodyOffset.y * this.modelScale;
        for (LegData leg : this.legs) {
            leg.getLegPart().y = leg.getLegPart().y - (leg.getCurrentYOffset() - this.bodyOffset.y) * this.modelScale;
        }
    }

    private float getGround(Level level, @NotNull Vec3 pos, float fallbackY) {
        float resolvedHeight = fallbackY;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos(pos.x, pos.y + this.raycastYOffset, pos.z);
        boolean ground = false;
        int depth = 0;
        while (depth < this.maxRaycastDepth && !ground) {
            BlockState state = level.getBlockState(cursor);
            if (!state.isAir() && state.getFluidState().isEmpty()) {
                VoxelShape shape = state.getCollisionShape(level, cursor);
                if (!shape.isEmpty()) {
                    resolvedHeight = (float) cursor.getY() + (float) shape.max(Direction.Axis.Y);
                    ground = true;
                }
            }
            if (!ground) {
                cursor.move(0, -1, 0);
                depth = depth + 1;
            }
        }
        return resolvedHeight;
    }

    @Contract("_ -> new")
    private @NotNull Footprint calculateFootprint(@NonNull ModelPart part) {
        final float[] bounds = {Float.MAX_VALUE, -Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE};
        part.visit(new PoseStack(), (pose, path, index, cube) -> {
            bounds[0] = Math.min(bounds[0], cube.minX);
            bounds[1] = Math.max(bounds[1], cube.maxX);
            bounds[2] = Math.min(bounds[2], cube.minZ);
            bounds[3] = Math.max(bounds[3], cube.maxZ);
        });
        return new Footprint(bounds[0] == Float.MAX_VALUE ? 0.0F : bounds[0], bounds[1] == -Float.MAX_VALUE ? 0.0F : bounds[1], bounds[2] == Float.MAX_VALUE ? 0.0F : bounds[2], bounds[3] == -Float.MAX_VALUE ? 0.0F : bounds[3]);
    }

    public void clearRegistry() {
        this.legs.clear();
        this.bodyOffset.set(0.0F, 0.0F, 0.0F);
        this.firstUpdate = true;
        this.lastExpectedGroundY = 0.0F;
        this.lastNanos = -1L;
    }

    @OnlyIn(Dist.CLIENT)
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @FieldDefaults(level = AccessLevel.PRIVATE)
    private static final class Footprint {
        float minX, maxX, minZ, maxZ;
    }

    @OnlyIn(Dist.CLIENT)
    @FunctionalInterface
    public interface PositionProvider<E extends LivingEntity> {
        @Nullable Vec3 getWorldPosition(@NotNull E entity, float partialTick, @NotNull List<ModelPart> chain);
    }
}
