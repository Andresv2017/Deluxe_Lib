package net.darkblade.deluxelib.block;

import net.darkblade.deluxelib.DeluxeLib;
import net.darkblade.deluxelib.client.render.NumpadAxisTuner;
import net.minecraft.ChatFormatting;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.client.event.InputEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

@Mod.EventBusSubscriber(modid = DeluxeLib.ID, value = Dist.CLIENT)
public final class StatueTuner extends NumpadAxisTuner {
    private static final StatueTuner INSTANCE = new StatueTuner();

    private static final float POS_STEP = 0.02F;
    private static final float SCALE_STEP = 0.05F;

    private @Nullable StatueConfig target;

    private @Nullable Float x;
    private @Nullable Float y;
    private @Nullable Float z;
    private @Nullable Float scale;

    private StatueTuner() {}

    public static boolean toggle() {
        INSTANCE.active = !INSTANCE.active;
        return INSTANCE.active;
    }

    public static void setTarget(StatueConfig config) {
        if (INSTANCE.target != config) {
            INSTANCE.target = config;
            INSTANCE.resetValues();
        }
    }

    public static void reset() {
        INSTANCE.resetValues();
    }

    public static float x(StatueConfig config) {
        if (!INSTANCE.active || INSTANCE.target != config) return config.x();
        if (INSTANCE.x == null) INSTANCE.x = config.x();
        return INSTANCE.x;
    }

    public static float y(StatueConfig config) {
        if (!INSTANCE.active || INSTANCE.target != config) return config.y();
        if (INSTANCE.y == null) INSTANCE.y = config.y();
        return INSTANCE.y;
    }

    public static float z(StatueConfig config) {
        if (!INSTANCE.active || INSTANCE.target != config) return config.z();
        if (INSTANCE.z == null) INSTANCE.z = config.z();
        return INSTANCE.z;
    }

    public static float scale(StatueConfig config) {
        if (!INSTANCE.active || INSTANCE.target != config) return config.scale();
        if (INSTANCE.scale == null) INSTANCE.scale = config.scale();
        return INSTANCE.scale;
    }

    @Override
    protected void resetValues() {
        this.x = null;
        this.y = null;
        this.z = null;
        this.scale = null;
    }

    @Override
    protected boolean handleKey(int key) {
        if (this.target == null) {
            return false;
        }
        StatueConfig config = this.target;
        return nudge(key,
            new KeyAxis(GLFW.GLFW_KEY_KP_8, GLFW.GLFW_KEY_KP_2, POS_STEP, d -> this.z = z(config) + d),
            new KeyAxis(GLFW.GLFW_KEY_KP_4, GLFW.GLFW_KEY_KP_6, POS_STEP, d -> this.x = x(config) + d),
            new KeyAxis(GLFW.GLFW_KEY_KP_3, GLFW.GLFW_KEY_KP_9, POS_STEP, d -> this.y = y(config) + d),
            new KeyAxis(GLFW.GLFW_KEY_KP_1, GLFW.GLFW_KEY_KP_7, SCALE_STEP,
                d -> this.scale = Math.max(0.05F, scale(config) + d)));
    }

    @Override
    protected Component status() {
        if (this.target == null) {
            return Component.literal("[STATUE] no target").withStyle(ChatFormatting.AQUA);
        }
        return Component.literal(String.format("[STATUE:%s] x %.2f | y %.2f | z %.2f | scale %.2f",
                        this.target.name(), x(this.target), y(this.target), z(this.target), scale(this.target)))
                .withStyle(ChatFormatting.AQUA);
    }

    @Override
    protected void printValues(@NotNull LocalPlayer player) {
        if (this.target == null) {
            return;
        }
        player.sendSystemMessage(Component.literal(
                        "[statuetune] paste over the pose args in the '" + this.target.name()
                                + "' StatueConfig(...) call at its own registration site:")
                .withStyle(ChatFormatting.GOLD));
        player.sendSystemMessage(Component.literal(String.format(
                        "%.3fF, %.3fF, %.3fF, %.3fF,   // x, y, z, scale",
                        x(this.target), y(this.target), z(this.target), scale(this.target)))
                .withStyle(ChatFormatting.GREEN));
    }

    @SubscribeEvent
    public static void onKeyInput(InputEvent.@NotNull Key event) {
        INSTANCE.handleInput(event.getKey(), event.getAction());
    }

    public static Component helpMessage(boolean enabled) {
        if (!enabled) {
            return Component.literal("[statuetune] tuner OFF").withStyle(ChatFormatting.GRAY);
        }
        String target = INSTANCE.target == null ? "none" : INSTANCE.target.name();
        return Component.literal("[statuetune] tuner ON (target: " + target + ") — NUMPAD: "
                        + "8/2 Z, 4/6 X, 9/3 Y, 7/1 scale. 0 prints, . resets")
                .withStyle(ChatFormatting.GOLD);
    }
}
