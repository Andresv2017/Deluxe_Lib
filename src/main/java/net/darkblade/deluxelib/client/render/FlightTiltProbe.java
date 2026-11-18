package net.darkblade.deluxelib.client.render;

import net.darkblade.deluxelib.anim.Animatable;
import net.darkblade.deluxelib.anim.Animation;
import net.darkblade.deluxelib.entity.AbstractFlyingEntity;
import net.darkblade.deluxelib.entity.FlightTilt;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.HierarchicalModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.PrintWriter;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Records, once per tick, everything that goes into one flying creature's lean, to a CSV under
 * {@code <game dir>/deluxelib/tiltprobe/}: what the tilt saw (movement and yaw change), its
 * internal state and targets, the pitch/roll it produced, the {@code flightPitch}/{@code
 * flightRoll} fields after the subclass had its say, the renderer's pivot, the clips playing,
 * and the rotation of every bone down to {@link #BONE_DEPTH} levels.
 *
 * <p>{@code /deluxelib debug tiltprobe [entity type]} starts it on the creature you ride, else the
 * one you look at within 64 blocks, else the nearest flying one within 64 blocks (only of that
 * type when one is given); run it again to stop. Samples
 * are taken while the creature is rendered, so keep it on screen.
 *
 * <p>Three yaw columns: {@code yawDeltaTilt} is what the tilt banked from (measured against its
 * own last sample), {@code yawDeltaYRotO} is {@code yRot - yRotO}, and {@code yawDeltaSeen} the
 * change since the previous recorded row. {@code yawDeltaYRotO} reading 0 while the others do
 * not means something overwrites {@code yRotO} during the tick (the ridden pegasus does).
 */
@OnlyIn(Dist.CLIENT)
public final class FlightTiltProbe {
    private static final int BONE_DEPTH = 4;
    private static final double SEARCH_RADIUS = 64.0;
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    private static int targetId = -1;
    private static @Nullable PrintWriter out;
    private static @Nullable Path file;
    private static int lastTick = Integer.MIN_VALUE;
    private static float lastYaw;
    private static @Nullable List<String> bonePaths;
    private static int rows;

    private static @Nullable Field childrenField;

    private FlightTiltProbe() {}

    public static boolean isActive() {
        return out != null;
    }

    /** Starts on a target, or stops if already recording. Returns the chat feedback. */
    public static Component toggle(@Nullable EntityType<?> type) {
        if (isActive()) {
            return stop();
        }
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || mc.level == null) {
            return Component.literal("[tiltprobe] no world").withStyle(ChatFormatting.RED);
        }
        AbstractFlyingEntity target = pickTarget(mc, player, type);
        if (target == null) {
            return Component.literal("[tiltprobe] no " + (type == null ? "flying creature" : type.getDescriptionId())
                            + " ridden, aimed at or within 64 blocks").withStyle(ChatFormatting.RED);
        }
        try {
            Path dir = mc.gameDirectory.toPath().resolve("deluxelib").resolve("tiltprobe");
            Files.createDirectories(dir);
            String typeName = EntityType.getKey(target.getType()).getPath();
            file = dir.resolve(typeName + "-" + target.getId() + "-" + LocalDateTime.now().format(STAMP) + ".csv");
            out = new PrintWriter(Files.newBufferedWriter(file, StandardCharsets.UTF_8));
        } catch (IOException e) {
            out = null;
            return Component.literal("[tiltprobe] cannot write: " + e.getMessage()).withStyle(ChatFormatting.RED);
        }
        targetId = target.getId();
        lastTick = Integer.MIN_VALUE;
        lastYaw = target.getYRot();
        bonePaths = null;
        rows = 0;
        return Component.literal("[tiltprobe] recording " + target.getName().getString() + " #" + targetId
                + " to " + file + " — run again to stop").withStyle(ChatFormatting.GREEN);
    }

    public static Component stop() {
        if (out != null) {
            out.close();
        }
        out = null;
        targetId = -1;
        return Component.literal("[tiltprobe] stopped, " + rows + " rows in " + file).withStyle(ChatFormatting.GRAY);
    }

    /**
     * Ridden, else aimed at within 64 blocks (the vanilla crosshair pick stops at reach distance,
     * which missed a creature flying overhead), else the nearest. With {@code type}, only that kind.
     */
    private static @Nullable AbstractFlyingEntity pickTarget(Minecraft mc, Player player, @Nullable EntityType<?> type) {
        Predicate<Entity> wanted = e -> e instanceof AbstractFlyingEntity && (type == null || e.getType() == type);
        if (player.getVehicle() != null && wanted.test(player.getVehicle())) {
            return (AbstractFlyingEntity) player.getVehicle();
        }
        Vec3 eye = player.getEyePosition();
        Vec3 reach = player.getViewVector(1.0F).scale(SEARCH_RADIUS);
        AABB swept = player.getBoundingBox().expandTowards(reach).inflate(1.0);
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(player, eye, eye.add(reach), swept,
                wanted, SEARCH_RADIUS * SEARCH_RADIUS);
        if (hit != null) {
            return (AbstractFlyingEntity) hit.getEntity();
        }
        return mc.level.getEntitiesOfClass(AbstractFlyingEntity.class,
                        player.getBoundingBox().inflate(SEARCH_RADIUS), wanted::test)
                .stream()
                .min(Comparator.comparingDouble(e -> e.distanceToSqr(player)))
                .orElse(null);
    }

    /** Called by {@link FlyingMobRenderer} after it has rendered {@code entity}, bones still posed. */
    static void sample(AbstractFlyingEntity entity, EntityModel<?> model, float pivot, float partialTicks) {
        PrintWriter writer = out;
        if (writer == null || entity.getId() != targetId || entity.tickCount == lastTick) {
            return;
        }
        boolean firstRow = lastTick == Integer.MIN_VALUE;
        lastTick = entity.tickCount;

        List<ModelPart> bones = new ArrayList<>();
        if (bonePaths == null) {
            bonePaths = new ArrayList<>();
            if (model instanceof HierarchicalModel<?> hierarchical) {
                collect(hierarchical.root(), "", 0, bonePaths, bones);
            }
            writer.println(header(bonePaths));
        } else if (model instanceof HierarchicalModel<?> hierarchical) {
            collect(hierarchical.root(), "", 0, new ArrayList<>(), bones);
        }

        FlightTilt tilt = entity.flightTilt();
        float yawSeen = firstRow ? 0.0F : Mth.wrapDegrees(entity.getYRot() - lastYaw);
        lastYaw = entity.getYRot();
        double dx = entity.getX() - entity.xo;
        double dy = entity.getY() - entity.yo;
        double dz = entity.getZ() - entity.zo;
        Minecraft mc = Minecraft.getInstance();
        boolean riddenByMe = mc.player != null && mc.player.getVehicle() == entity;

        StringBuilder row = new StringBuilder();
        add(row, entity.tickCount);
        add(row, f(partialTicks));
        add(row, phase(entity));
        add(row, riddenByMe ? 1 : 0);
        add(row, entity.isVehicle() ? 1 : 0);
        add(row, entity.isFlightHovering() ? 1 : 0);
        add(row, f(dx));
        add(row, f(dy));
        add(row, f(dz));
        add(row, f(Math.sqrt(dx * dx + dz * dz)));
        add(row, f(entity.getYRot()));
        add(row, f(entity.yBodyRot));
        add(row, f(tilt.lastYawDelta()));
        add(row, f(Mth.wrapDegrees(entity.getYRot() - entity.yRotO)));
        add(row, f(yawSeen));
        add(row, tilt.lastAirborne() ? 1 : 0);
        add(row, f(tilt.lastPitchAuthority()));
        add(row, f(tilt.lastMaxPitch()));
        add(row, f(tilt.lastMaxRoll()));
        add(row, f(tilt.lastExtraPitch()));
        add(row, f(tilt.forwardSpeed()));
        add(row, f(tilt.climbSpeed()));
        add(row, f(tilt.turnRate()));
        add(row, f(tilt.acceleration()));
        add(row, f(tilt.lastPathWeight()));
        add(row, f(tilt.lastTargetPitch()));
        add(row, f(tilt.lastTargetRoll()));
        add(row, f(tilt.pitch(1.0F)));
        add(row, f(tilt.roll(1.0F)));
        add(row, f(tilt.rollLag(1.0F)));
        add(row, f(tilt.look(1.0F)));
        add(row, f(entity.flightPitch));
        add(row, f(entity.flightRoll));
        add(row, f(pivot));
        add(row, f(entity.getBbHeight()));
        add(row, clips(entity));
        for (int i = 0; i < bonePaths.size(); i++) {
            ModelPart bone = i < bones.size() ? bones.get(i) : null;
            add(row, bone == null ? "" : f(bone.xRot * Mth.RAD_TO_DEG));
            add(row, bone == null ? "" : f(bone.yRot * Mth.RAD_TO_DEG));
            add(row, bone == null ? "" : f(bone.zRot * Mth.RAD_TO_DEG));
        }
        row.setLength(row.length() - 1);
        writer.println(row);
        if (++rows % 20 == 0) {
            writer.flush();
        }
        if (mc.player != null) {
            mc.player.displayClientMessage(Component.literal(String.format(Locale.ROOT,
                    "[tiltprobe #%d] %d rows  %s  pitch %+.1f roll %+.1f  yaw tilt/seen %+.1f/%+.1f",
                    targetId, rows, phase(entity), entity.flightPitch, entity.flightRoll,
                    tilt.lastYawDelta(), yawSeen)), true);
        }
    }

    private static String header(List<String> paths) {
        StringBuilder h = new StringBuilder("tick,partialTick,phase,riddenByMe,isVehicle,hovering,"
                + "dx,dy,dz,horiz,yRot,yBodyRot,yawDeltaTilt,yawDeltaYRotO,yawDeltaSeen,"
                + "airborne,pitchAuthority,maxPitch,maxRoll,extraPitch,forwardSpeed,climbSpeed,turnRate,accel,"
                + "pathWeight,targetPitch,targetRoll,tiltPitch,tiltRoll,rollLag,look,"
                + "flightPitch,flightRoll,pivot,bbHeight,clips");
        for (String path : paths) {
            h.append(',').append(path).append(".x,").append(path).append(".y,").append(path).append(".z");
        }
        return h.toString();
    }

    /** Depth-first, children in name order, so every row lists the bones the same way. */
    private static void collect(ModelPart part, String path, int depth, List<String> paths, List<ModelPart> parts) {
        if (depth >= BONE_DEPTH) {
            return;
        }
        Map<String, ModelPart> children = children(part);
        if (children == null) {
            return;
        }
        children.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(e -> {
                    String childPath = path.isEmpty() ? e.getKey() : path + "/" + e.getKey();
                    paths.add(childPath);
                    parts.add(e.getValue());
                    collect(e.getValue(), childPath, depth + 1, paths, parts);
                });
    }

    @SuppressWarnings("unchecked")
    private static @Nullable Map<String, ModelPart> children(ModelPart part) {
        try {
            if (childrenField == null) {
                childrenField = ObfuscationReflectionHelper.findField(ModelPart.class, "f_104213_");
            }
            return (Map<String, ModelPart>) childrenField.get(part);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    private static String phase(AbstractFlyingEntity e) {
        if (e.isDeadOrDying()) return "DEAD";
        if (e.isTakingOff()) return "TAKEOFF";
        if (e.isLanding()) return "LAND";
        if (e.isSeekingGround()) return "SEEK";
        if (e.isFlying()) return "FLY";
        return "GROUND";
    }

    private static String clips(Entity entity) {
        if (!(entity instanceof Animatable<?> animatable)) {
            return "";
        }
        StringBuilder names = new StringBuilder();
        for (int layer = 0; layer < 4; layer++) {
            Animation current = animatable.animator().getCurrent(layer);
            String name = current.getName();
            if (!name.isEmpty() && !name.equalsIgnoreCase("empty")) {
                if (names.length() > 0) names.append('|');
                names.append(layer).append(':').append(name);
            }
        }
        return names.toString();
    }

    private static void add(StringBuilder row, Object value) {
        row.append(value).append(',');
    }

    private static String f(double value) {
        return String.format(Locale.ROOT, "%.4f", value);
    }
}
