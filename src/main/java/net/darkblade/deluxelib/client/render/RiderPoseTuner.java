package net.darkblade.deluxelib.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.NotNull;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;

/**
 * Live, in-game tuner for the rider seat transform — mount the mob, run {@code /riderpose}, and
 * nudge the rider around with the NUMPAD until it sits right, then copy the printed numbers into
 * the renderer's {@code applyRiderTransform}. Debug tool: client-side only, local player only,
 * state is global and not persisted.
 *
 * <p>Numpad controls while active (and riding):
 * <ul>
 *   <li>{@code 5} — switch between MOVE and ROTATE mode</li>
 *   <li>MOVE: {@code 8}/{@code 2} forward/back, {@code 4}/{@code 6} left/right,
 *       {@code 9}/{@code 3} up/down</li>
 *   <li>ROTATE: {@code 8}/{@code 2} pitch (X), {@code 4}/{@code 6} yaw (Y),
 *       {@code 7}/{@code 1} roll (Z)</li>
 *   <li>{@code 0} — print the current offset as ready-to-paste code in chat</li>
 *   <li>{@code .} — reset everything to zero</li>
 * </ul>
 */
@OnlyIn(Dist.CLIENT)
public final class RiderPoseTuner {
    private static final float POS_STEP = 0.05F;
    private static final float ROT_STEP = 5.0F;

    private static boolean active;
    private static boolean rotateMode;
    private static final Vector3f offset = new Vector3f();
    /** Degrees; applied as Y (yaw), then X (pitch), then Z (roll). */
    private static final Vector3f rotation = new Vector3f();

    public static boolean toggle() {
        active = !active;
        return active;
    }

    public static boolean isActive() {
        return active;
    }

    public static void reset() {
        offset.zero();
        rotation.zero();
    }

    /**
     * Applied by {@link RiderPassengerLayer} right after the handler's own
     * {@code applyRiderTransform}, for the local player only — so the nudges preview live in the
     * exact same frame the handler's numbers live in.
     */
    public static void apply(@NotNull PoseStack poseStack) {
        if (!active) {
            return;
        }
        poseStack.translate(offset.x, offset.y, offset.z);
        if (rotation.y != 0.0F) poseStack.mulPose(Axis.YP.rotationDegrees(rotation.y));
        if (rotation.x != 0.0F) poseStack.mulPose(Axis.XP.rotationDegrees(rotation.x));
        if (rotation.z != 0.0F) poseStack.mulPose(Axis.ZP.rotationDegrees(rotation.z));
    }

    public static void onKey(int key, int action) {
        if (!active || action == GLFW.GLFW_RELEASE) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null || mc.player == null || !mc.player.isPassenger()) {
            return;
        }
        boolean handled = true;
        switch (key) {
            case GLFW.GLFW_KEY_KP_5 -> rotateMode = !rotateMode;
            case GLFW.GLFW_KEY_KP_DECIMAL -> reset();
            case GLFW.GLFW_KEY_KP_0 -> {
                print(mc.player);
                return;
            }
            default -> handled = rotateMode ? nudgeRotation(key) : nudgeOffset(key);
        }
        if (handled) {
            mc.player.displayClientMessage(status(), true);
        }
    }

    // Seat-frame axes: +Y is down, +Z is toward the tail — key directions below are chosen by
    // their VISUAL effect (numpad 8 pushes the rider toward the head, 9 raises him, etc.).
    private static boolean nudgeOffset(int key) {
        switch (key) {
            case GLFW.GLFW_KEY_KP_8 -> offset.z -= POS_STEP;
            case GLFW.GLFW_KEY_KP_2 -> offset.z += POS_STEP;
            case GLFW.GLFW_KEY_KP_4 -> offset.x -= POS_STEP;
            case GLFW.GLFW_KEY_KP_6 -> offset.x += POS_STEP;
            case GLFW.GLFW_KEY_KP_9 -> offset.y -= POS_STEP;
            case GLFW.GLFW_KEY_KP_3 -> offset.y += POS_STEP;
            default -> {
                return false;
            }
        }
        return true;
    }

    private static boolean nudgeRotation(int key) {
        switch (key) {
            case GLFW.GLFW_KEY_KP_8 -> rotation.x -= ROT_STEP;
            case GLFW.GLFW_KEY_KP_2 -> rotation.x += ROT_STEP;
            case GLFW.GLFW_KEY_KP_4 -> rotation.y -= ROT_STEP;
            case GLFW.GLFW_KEY_KP_6 -> rotation.y += ROT_STEP;
            case GLFW.GLFW_KEY_KP_7 -> rotation.z -= ROT_STEP;
            case GLFW.GLFW_KEY_KP_1 -> rotation.z += ROT_STEP;
            default -> {
                return false;
            }
        }
        return true;
    }

    private static Component status() {
        return Component.literal(String.format("[%s] pos %.2f %.2f %.2f | rot %.0f %.0f %.0f",
                        rotateMode ? "ROTATE" : "MOVE",
                        offset.x, offset.y, offset.z, rotation.x, rotation.y, rotation.z))
                .withStyle(rotateMode ? ChatFormatting.AQUA : ChatFormatting.YELLOW);
    }

    private static void print(@NotNull Player player) {
        StringBuilder code = new StringBuilder();
        code.append(String.format("poseStack.translate(%.3fF, %.3fF, %.3fF);", offset.x, offset.y, offset.z));
        if (rotation.y != 0.0F) code.append(String.format(" mulPose(Axis.YP, %.1f°);", rotation.y));
        if (rotation.x != 0.0F) code.append(String.format(" mulPose(Axis.XP, %.1f°);", rotation.x));
        if (rotation.z != 0.0F) code.append(String.format(" mulPose(Axis.ZP, %.1f°);", rotation.z));
        player.displayClientMessage(Component.literal("[riderpose] additional transform on top of applyRiderTransform:")
                .withStyle(ChatFormatting.GOLD), false);
        player.displayClientMessage(Component.literal(code.toString()).withStyle(ChatFormatting.GREEN), false);
    }

    public static Component helpMessage(boolean enabled) {
        if (!enabled) {
            return Component.literal("[riderpose] tuner OFF").withStyle(ChatFormatting.GRAY);
        }
        return Component.literal("[riderpose] tuner ON — mount and use the NUMPAD: "
                        + "8/2 fwd/back, 4/6 left/right, 9/3 up/down, 5 toggles rotate mode "
                        + "(then 8/2 pitch, 4/6 yaw, 7/1 roll), 0 prints code, . resets")
                .withStyle(ChatFormatting.GOLD);
    }

    private RiderPoseTuner() {}
}
