package net.darkblade.deluxelib.client.model;

import com.mojang.blaze3d.vertex.PoseStack;
import lombok.experimental.UtilityClass;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.HierarchicalModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.AnimationState;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.darkblade.deluxelib.client.render.RenderUtil;
import net.darkblade.deluxelib.mixin.accessor.LivingEntityRendererAccessor;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Consumer;

@OnlyIn(Dist.CLIENT)
@UtilityClass
public class ModelUtils {
    public final float MODEL_SCALE = 16.0F;
    private final Map<EntityModel<?>, List<List<ModelPart>>> BONE_CHAINS_CACHE = new WeakHashMap<>();

    public void applyHeadRotations(@NotNull ModelPart head, float headYaw, float headPitch, float maxYaw, float maxPitch) {
        head.yRot = (float) Math.toRadians(Math.max(-maxYaw, Math.min(maxYaw, headYaw)));
        head.xRot = (float) Math.toRadians(Math.max(-maxPitch, Math.min(maxPitch, headPitch)));
    }

    public void resetPoses(@NotNull HierarchicalModel<?> model) {
        model.root().getAllParts().forEach(ModelPart::resetPose);
    }

    public void setPartsVisible(@NotNull Iterable<ModelPart> parts, boolean visible) {
        parts.forEach(part -> part.visible = visible);
    }

    public float getAnimationProgress(@NotNull AnimationState state, float ageInTicks) {
        return state.isStarted() ? Mth.clamp((ageInTicks - (float) state.getAccumulatedTime()) / 1000.0F, 0.0F, 1.0F) : 0.0F;
    }

    public void applyVibration(@NotNull ModelPart part, float intensity, float speed, float ageInTicks) {
        float offset = Mth.sin(ageInTicks * speed) * intensity;
        part.x += offset;
        part.y += Mth.cos(ageInTicks * speed) * intensity;
    }

    public void setScaleRecursive(@NotNull ModelPart root, float scaleX, float scaleY, float scaleZ) {
        root.xScale = scaleX;
        root.yScale = scaleY;
        root.zScale = scaleZ;
        root.children.values().forEach(child -> ModelUtils.setScaleRecursive(child, scaleX, scaleY, scaleZ));
    }

    public void lerpPartPose(@NotNull ModelPart target, @NotNull ModelPart from, @NotNull ModelPart to, float delta) {
        target.x = Mth.lerp(delta, from.x, to.x);
        target.y = Mth.lerp(delta, from.y, to.y);
        target.z = Mth.lerp(delta, from.z, to.z);
        target.xRot = Mth.lerp(delta, from.xRot, to.xRot);
        target.yRot = Mth.lerp(delta, from.yRot, to.yRot);
        target.zRot = Mth.lerp(delta, from.zRot, to.zRot);
        target.xScale = Mth.lerp(delta, from.xScale, to.xScale);
        target.yScale = Mth.lerp(delta, from.yScale, to.yScale);
        target.zScale = Mth.lerp(delta, from.zScale, to.zScale);
    }

    public void rotateTowardsTarget(@NotNull ModelPart part, @NotNull Vector3f targetPos, @NotNull Vector3f partWorldPos, float partialTicks) {
        float deltaX = targetPos.x() - partWorldPos.x();
        float deltaY = targetPos.y() - partWorldPos.y();
        float deltaZ = targetPos.z() - partWorldPos.z();
        part.xRot = Mth.rotLerp(partialTicks, part.xRot, (float) (-(Mth.atan2(deltaY, Mth.sqrt(Mth.square(deltaX) + Mth.square(deltaZ))))));
        part.yRot = Mth.rotLerp(partialTicks, part.yRot, (float) (Mth.atan2(deltaZ, deltaX)));
    }

    public void setupEntityPose(@NotNull LivingEntity entity, @NotNull LivingEntityRenderer<?, ?> renderer, @NotNull PoseStack stack, float partialTick) {
        LivingEntityRendererAccessor accessor = (LivingEntityRendererAccessor) renderer;
        float f = Mth.rotLerp(partialTick, entity.yBodyRotO, entity.yBodyRot);
        accessor.invokeSetupRotations(entity, stack, accessor.invokeGetBob(entity, partialTick), f, partialTick);
        stack.scale(-1.0F, -1.0F, 1.0F);
        accessor.invokeScale(entity, stack, partialTick);
        stack.translate(0.0F, -1.501F, 0.0F);
    }

    @SuppressWarnings("unchecked")
    @Contract("_, _, _, _ -> new")
    private @NotNull <T extends LivingEntity> PartTransform getPartTransform(@NotNull T entity, float partialTick, @Nullable Vec3 localOffset, @NotNull List<ModelPart> chain) {
        PoseStack matrix = new PoseStack();
        Vec3 lerpPos = RenderUtil.getInterpolatedPosition(entity, partialTick);
        matrix.translate(lerpPos.x, lerpPos.y, lerpPos.z);
        float f = Mth.rotLerp(partialTick, entity.yBodyRotO, entity.yBodyRot);
        LivingEntityRenderer<T, ?> renderer = (LivingEntityRenderer<T, ?>) RenderUtil.getRawRenderer(entity).get();
        LivingEntityRendererAccessor accessor = (LivingEntityRendererAccessor) renderer;
        accessor.invokeSetupRotations(entity, matrix, accessor.invokeGetBob(entity, partialTick), f, partialTick);
        matrix.scale(-1.0F, -1.0F, 1.0F);
        accessor.invokeScale(entity, matrix, partialTick);
        matrix.translate(0.0F, -1.501F, 0.0F);
        for (ModelPart part : chain) {
            part.translateAndRotate(matrix);
        }
        if (localOffset != null) {
            matrix.translate(localOffset.x, localOffset.y, localOffset.z);
        }
        Vector4f posVec = matrix.last().pose().transform(new Vector4f(0.0F, 0.0F, 0.0F, 1.0F));
        Vector4f dirVec = matrix.last().pose().transform(new Vector4f(0.0F, 0.0F, -1.0F, 0.0F));
        return new PartTransform(new Vec3(posVec.x(), posVec.y(), posVec.z()), new Vec3(dirVec.x(), dirVec.y(), dirVec.z()).normalize());
    }

    public @NotNull <T extends LivingEntity> Vec3 getWorldPosFromPart(@NotNull T entity, float partialTick, @Nullable Vec3 localOffset, @NotNull List<ModelPart> chain) {
        return ModelUtils.getPartTransform(entity, partialTick, localOffset, chain).pos;
    }

    public @NotNull <T extends LivingEntity> Vec3 getDirFromPart(@NotNull T entity, float partialTick, @Nullable Vec3 localOffset, @NotNull List<ModelPart> chain) {
        return ModelUtils.getPartTransform(entity, partialTick, localOffset, chain).forward;
    }

    public @Nullable String getModelPartPath(@NotNull ModelPart root, @NotNull ModelPart target) {
        String finalPath = null;
        for (var entry : root.children.entrySet()) {
            String path = ModelUtils.findPartPath(entry.getKey(), entry.getValue(), target);
            if (path != null) {
                finalPath = path;
                break;
            }
        }
        return finalPath;
    }

    private @Nullable String findPartPath(String currentPath, @NotNull ModelPart current, @NotNull ModelPart target) {
        String result = null;
        if (current == target) {
            result = currentPath;
        } else {
            for (Map.Entry<String, ModelPart> entry : current.children.entrySet()) {
                String childPath = currentPath + "/" + entry.getKey();
                String subResult = ModelUtils.findPartPath(childPath, entry.getValue(), target);
                if (subResult != null) {
                    result = subResult;
                    break;
                }
            }
        }
        return result;
    }

    public @Nullable ModelPart findPartByName(@NotNull ModelPart current, @NotNull String name) {
        ModelPart result = current.children.get(name);
        if (result == null) {
            for (ModelPart child : current.children.values()) {
                ModelPart found = ModelUtils.findPartByName(child, name);
                if (found != null) {
                    result = found;
                    break;
                }
            }
        }
        return result;
    }

    public @Nullable List<ModelPart> getModelPartChain(@NotNull ModelPart root, @NotNull ModelPart target) {
        List<ModelPart> chain = new ArrayList<>();
        List<ModelPart> result = null;
        if (ModelUtils.buildPartChain(root, target, chain)) {
            result = chain;
        }
        return result;
    }

    private boolean buildPartChain(@NotNull ModelPart current, @NotNull ModelPart target, @NotNull List<ModelPart> out) {
        boolean found = false;
        out.add(current);
        if (current == target) {
            found = true;
        } else {
            for (ModelPart child : current.children.values()) {
                if (ModelUtils.buildPartChain(child, target, out)) {
                    found = true;
                    break;
                }
            }
            if (!found) {
                out.remove(out.size() - 1);
            }
        }
        return found;
    }

    public void forEachSurfacePoint(@NotNull PoseStack stack, @NotNull ModelPart part, float step, @NotNull Consumer<Vector3f> pointConsumer) {
        part.visit(stack, (pose, path, index, cube) -> {
            Matrix4f matrix = pose.pose();
            float eps = 0.001F;
            float[][] faces = {{cube.minX, cube.maxX, cube.minY, cube.maxY, cube.minZ}, {cube.minX, cube.maxX, cube.minY, cube.maxY, cube.maxZ}, {cube.minX, cube.maxX, cube.minZ, cube.maxZ, cube.minY}, {cube.minX, cube.maxX, cube.minZ, cube.maxZ, cube.maxY}, {cube.minY, cube.maxY, cube.minZ, cube.maxZ, cube.minX}, {cube.minY, cube.maxY, cube.minZ, cube.maxZ, cube.maxX}};
            for (int i = 0; i < faces.length; i++) {
                float[] r = faces[i];
                ModelUtils.processFace(matrix, r[0], r[1], r[2], r[3], r[4], step, eps, i / 2, pointConsumer);
            }
        });
    }

    private void processFace(@NotNull Matrix4f matrix, float aMin, float aMax, float bMin, float bMax, float constant, float step, float eps, int mode, @NotNull Consumer<Vector3f> consumer) {
        float a = aMin;
        while (a <= aMax + eps) {
            float b = bMin;
            while (b <= bMax + eps) {
                float curA = Math.min(a, aMax);
                float curB = Math.min(b, bMax);
                Vector4f v = new Vector4f();
                if (mode == 0) {
                    v.set(curA / MODEL_SCALE, curB / MODEL_SCALE, constant / MODEL_SCALE, 1.0F);
                } else if (mode == 1) {
                    v.set(curA / MODEL_SCALE, constant / MODEL_SCALE, curB / MODEL_SCALE, 1.0F);
                } else {
                    v.set(constant / MODEL_SCALE, curA / MODEL_SCALE, curB / MODEL_SCALE, 1.0F);
                }
                matrix.transform(v);
                consumer.accept(new Vector3f(v.x(), v.y(), v.z()));
                if (b >= bMax) {
                    b = bMax + 1.0F;
                } else {
                    b += step;
                    if (b > bMax) {
                        b = bMax;
                    }
                }
            }
            if (a >= aMax) {
                a = aMax + 1.0F;
            } else {
                a += step;
                if (a > aMax) {
                    a = aMax;
                }
            }
        }
    }

    public @Nullable PartCollisionResult getClosestCollision(@NotNull AABB aabb, @NotNull PoseStack stack, @NotNull List<List<ModelPart>> chains, @NotNull RandomSource random) {
        PartCollisionResult closest = null;
        float minDistance = Float.MAX_VALUE;
        for (List<ModelPart> chain : chains) {
            PoseStack partStack = new PoseStack();
            partStack.last().pose().set(stack.last().pose());
            partStack.last().normal().set(stack.last().normal());
            for (ModelPart part : chain) {
                part.translateAndRotate(partStack);
            }
            ModelPart targetPart = chain.get(chain.size() - 1);
            if (targetPart.isEmpty()) {
                continue;
            }
            ModelPart.Cube cube = targetPart.getRandomCube(random);
            PartCollisionResult result = ModelUtils.calculateOBBCollision(aabb, partStack.last().pose(), cube, targetPart);
            if (result != null) {
                if (result.getDist() < minDistance) {
                    minDistance = result.getDist();
                    closest = result;
                }
            }
        }
        return closest;
    }

    public @Nullable PartCollisionResult calculateOBBCollision(@NotNull AABB aabb, @NotNull Matrix4f modelMatrix, ModelPart.@NotNull Cube cube, @NotNull ModelPart part) {
        float cubeMinX = cube.minX / MODEL_SCALE;
        float cubeMinY = cube.minY / MODEL_SCALE;
        float cubeMinZ = cube.minZ / MODEL_SCALE;
        float cubeMaxX = cube.maxX / MODEL_SCALE;
        float cubeMaxY = cube.maxY / MODEL_SCALE;
        float cubeMaxZ = cube.maxZ / MODEL_SCALE;
        Vector3f obbCenterLocal = new Vector3f((cubeMinX + cubeMaxX) * 0.5F, (cubeMinY + cubeMaxY) * 0.5F, (cubeMinZ + cubeMaxZ) * 0.5F);
        Vector3f obbExtents = new Vector3f((cubeMaxX - cubeMinX) * 0.5F, (cubeMaxY - cubeMinY) * 0.5F, (cubeMaxZ - cubeMinZ) * 0.5F);
        Vector4f centerWorld = modelMatrix.transform(new Vector4f(obbCenterLocal.x, obbCenterLocal.y, obbCenterLocal.z, 1.0F));
        Vector3f obbCenter = new Vector3f(centerWorld.x, centerWorld.y, centerWorld.z);
        Vector3f obbAxisX = new Vector3f(modelMatrix.m00(), modelMatrix.m01(), modelMatrix.m02()).normalize();
        Vector3f obbAxisY = new Vector3f(modelMatrix.m10(), modelMatrix.m11(), modelMatrix.m12()).normalize();
        Vector3f obbAxisZ = new Vector3f(modelMatrix.m20(), modelMatrix.m21(), modelMatrix.m22()).normalize();
        Vector3f aabbCenter = new Vector3f((float) aabb.getCenter().x, (float) aabb.getCenter().y, (float) aabb.getCenter().z);
        Vector3f aabbExtents = new Vector3f((float) (aabb.getXsize() * 0.5), (float) (aabb.getYsize() * 0.5), (float) (aabb.getZsize() * 0.5));
        Vector3f[] aabbAxes = {new Vector3f(1.0F, 0.0F, 0.0F), new Vector3f(0.0F, 1.0F, 0.0F), new Vector3f(0.0F, 0.0F, 1.0F)};
        Vector3f[] obbAxes = {obbAxisX, obbAxisY, obbAxisZ};
        Vector3f distanceVec = new Vector3f(obbCenter).sub(aabbCenter);
        boolean separated = false;
        for (Vector3f axis : aabbAxes) {
            if (ModelUtils.isSeparated(axis, distanceVec, aabbAxes, obbAxes, aabbExtents, obbExtents)) {
                separated = true;
            }
        }
        if (!separated) {
            for (Vector3f axis : obbAxes) {
                if (ModelUtils.isSeparated(axis, distanceVec, aabbAxes, obbAxes, aabbExtents, obbExtents)) {
                    separated = true;
                }
            }
        }
        if (!separated) {
            for (Vector3f aabbAxis : aabbAxes) {
                for (Vector3f obbAxis : obbAxes) {
                    Vector3f cross = new Vector3f(aabbAxis).cross(obbAxis);
                    if (ModelUtils.isSeparated(cross, distanceVec, aabbAxes, obbAxes, aabbExtents, obbExtents)) {
                        separated = true;
                    }
                }
            }
        }
        if (!separated) {
            return new PartCollisionResult(distanceVec.length(), ModelUtils.getClosestSurfacePoint(modelMatrix, cube, aabbCenter), Direction.UP, part);
        }
        return null;
    }

    private boolean isSeparated(@NotNull Vector3f axis, @NotNull Vector3f distVec, @NotNull Vector3f[] aabbAxes, @NotNull Vector3f[] obbAxes, @NotNull Vector3f aabbExtents, @NotNull Vector3f obbExtents) {
        if (axis.lengthSquared() < 0.0001F) {
            return false;
        }
        axis.normalize();
        float rA = aabbExtents.x * Math.abs(axis.dot(aabbAxes[0])) + aabbExtents.y * Math.abs(axis.dot(aabbAxes[1])) + aabbExtents.z * Math.abs(axis.dot(aabbAxes[2]));
        float rB = obbExtents.x * Math.abs(axis.dot(obbAxes[0])) + obbExtents.y * Math.abs(axis.dot(obbAxes[1])) + obbExtents.z * Math.abs(axis.dot(obbAxes[2]));
        return Math.abs(distVec.dot(axis)) > rA + rB;
    }

    @Contract("_, _, _ -> new")
    private @NotNull Vec3 getClosestSurfacePoint(Matrix4f matrix, ModelPart.@NotNull Cube cube, @NotNull Vector3f targetPos) {
        Vector3f bestPoint = new Vector3f();
        float bestDistSq = Float.MAX_VALUE;
        float step = 0.5F;
        float[][] faces = {{cube.minX, cube.maxX, cube.minY, cube.maxY, cube.minZ}, {cube.minX, cube.maxX, cube.minY, cube.maxY, cube.maxZ}, {cube.minX, cube.maxX, cube.minZ, cube.maxZ, cube.minY}, {cube.minX, cube.maxX, cube.minZ, cube.maxZ, cube.maxY}, {cube.minY, cube.maxY, cube.minZ, cube.maxZ, cube.minX}, {cube.minY, cube.maxY, cube.minZ, cube.maxZ, cube.maxX}};
        for (int i = 0; i < faces.length; i++) {
            float[] r = faces[i];
            int mode = i / 2;
            for (float a = r[0]; a <= r[1] + 0.001F; a += step) {
                float clampedA = Math.min(a, r[1]);
                for (float b = r[2]; b <= r[3] + 0.001F; b += step) {
                    float clampedB = Math.min(b, r[3]);
                    Vector4f v = new Vector4f();
                    if (mode == 0) {
                        v.set(clampedA / MODEL_SCALE, clampedB / MODEL_SCALE, r[4] / MODEL_SCALE, 1.0F);
                    } else if (mode == 1) {
                        v.set(clampedA / MODEL_SCALE, r[4] / MODEL_SCALE, clampedB / MODEL_SCALE, 1.0F);
                    } else {
                        v.set(r[4] / MODEL_SCALE, clampedA / MODEL_SCALE, clampedB / MODEL_SCALE, 1.0F);
                    }
                    matrix.transform(v);
                    Vector3f worldPos = new Vector3f(v.x(), v.y(), v.z());
                    float distSq = worldPos.distanceSquared(targetPos);
                    if (distSq < bestDistSq) {
                        bestDistSq = distSq;
                        bestPoint.set(worldPos);
                    }
                    if (b >= r[3]) {
                        break;
                    }
                }
                if (a >= r[1]) {
                    break;
                }
            }
        }
        return new Vec3(bestPoint);
    }

    public @NotNull List<List<ModelPart>> getOrCacheChains(@NotNull EntityModel<?> model) {
        if (BONE_CHAINS_CACHE.containsKey(model)) {
            return BONE_CHAINS_CACHE.get(model);
        }
        List<ModelPart> rootParts = new ArrayList<>();
        Class<?> clazz = model.getClass();
        while (clazz != null && clazz != Object.class) {
            for (Field field : clazz.getDeclaredFields()) {
                if (ModelPart.class.isAssignableFrom(field.getType())) {
                    field.setAccessible(true);
                    try {
                        Object val = field.get(model);
                        if (val instanceof ModelPart p) {
                            rootParts.add(p);
                        }
                    } catch (Exception ignored) {
                    }
                }
            }
            clazz = clazz.getSuperclass();
        }
        List<List<ModelPart>> chains = new ArrayList<>();
        for (ModelPart root : rootParts) {
            ModelUtils.buildChainRecursive(root, new ArrayList<>(), chains);
        }
        BONE_CHAINS_CACHE.put(model, chains);
        return chains;
    }

    private void buildChainRecursive(@NotNull ModelPart current, @NotNull List<ModelPart> chain, @NotNull List<List<ModelPart>> out) {
        List<ModelPart> next = new ArrayList<>(chain);
        next.add(current);
        out.add(next);
        for (ModelPart child : current.children.values()) {
            ModelUtils.buildChainRecursive(child, next, out);
        }
    }
}
