package net.darkblade.deluxelib.camera;

import net.darkblade.deluxelib.math.Interpolation;
// TAREA 14: restaurar el import al portar CameraShakeClientboundPacket
// import net.darkblade.deluxelib.network.packet.CameraShakeClientboundPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Fluent, one-shot camera shake dispatcher for server logic. Pick a target, tune the shake inline, and
 * {@link #fire()} — no builder or packet plumbing at the call site.
 *
 * <pre>{@code
 * ScreenShake.around(level)
 *         .duration(12).fadeOut(8).frequency(14f)
 *         .amplitude(0.35f).easing(Interpolation.EASE_OUT)
 *         .seed(entity.getId())
 *         .fire();
 *
 * ScreenShake.forPlayer(serverPlayer).duration(8).amplitude(0.2f).fire();
 * }</pre>
 *
 * For shakes you reuse across the codebase, register them once with {@link ScreenShakes} instead.
 */
public final class ScreenShake {

    private final ShakeProfile.Builder builder = ShakeProfile.builder();
    private final ServerLevel level;
    private final ServerPlayer player;
    private boolean replace = false;

    private ScreenShake(ServerLevel level, ServerPlayer player) {
        this.level = level;
        this.player = player;
    }

    /** Shakes every player currently in {@code level}. */
    public static @NotNull ScreenShake around(@NotNull ServerLevel level) {
        return new ScreenShake(Objects.requireNonNull(level, "level"), null);
    }

    /** Shakes a single player. */
    public static @NotNull ScreenShake forPlayer(@NotNull ServerPlayer player) {
        return new ScreenShake(null, Objects.requireNonNull(player, "player"));
    }

    public ScreenShake duration(int ticks) {
        builder.durationTicks(ticks);
        return this;
    }

    public ScreenShake fadeIn(int ticks) {
        builder.fadeInTicks(ticks);
        return this;
    }

    public ScreenShake fadeOut(int ticks) {
        builder.fadeOutTicks(ticks);
        return this;
    }

    public ScreenShake frequency(float value) {
        builder.frequency(value);
        return this;
    }

    public ScreenShake octaves(int value) {
        builder.octaves(value);
        return this;
    }

    public ScreenShake persistence(float value) {
        builder.persistence(value);
        return this;
    }

    public ScreenShake lacunarity(float value) {
        builder.lacunarity(value);
        return this;
    }

    public ScreenShake easing(Interpolation easing) {
        builder.easing(easing);
        return this;
    }

    public ScreenShake amplitude(float uniform) {
        builder.amplitude(uniform);
        return this;
    }

    public ScreenShake amplitude(float x, float y, float z) {
        builder.amplitude(x, y, z);
        return this;
    }

    public ScreenShake seed(long value) {
        builder.seed(value);
        return this;
    }

    /** Wipes any shakes already running on the target before applying this one. */
    public ScreenShake replacing() {
        this.replace = true;
        return this;
    }

    /** Builds the profile and ships it to the chosen target. */
    public void fire() {
        ShakeProfile profile = builder.build();
        // TAREA 14: descomentar al portar CameraShakeClientboundPacket. El paquete se borro en la
        // Tarea 0 junto con el bloque cliente; hasta que vuelva, fire() construye el perfil y no
        // lo envia a nadie.
        // if (player != null) {
        //     CameraShakeClientboundPacket.sendTo(player, profile, replace);
        // } else {
        //     CameraShakeClientboundPacket.sendAround(level, profile, replace);
        // }
    }

}
