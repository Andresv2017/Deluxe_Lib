package net.darkblade.deluxelib.camera;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Named catalog of reusable camera shakes. Register a {@link ShakeProfile} once (typically into a
 * {@code public static final} constant) and fire it anywhere by reference or by name.
 *
 * <pre>{@code
 * public static final ShakeProfile MINOTAUR_STOMP = ScreenShakes.register("minotaur_stomp",
 *         ShakeProfile.builder().durationTicks(12).fadeOutTicks(8)
 *                 .frequency(14f).amplitude(0.35f).easing(Interpolation.EASE_OUT).build());
 *
 * ScreenShakes.play(level, MINOTAUR_STOMP);          // whole level
 * ScreenShakes.play(serverPlayer, MINOTAUR_STOMP);   // one player
 * ScreenShakes.play(level, "minotaur_stomp");        // by name (e.g. from a command)
 * }</pre>
 *
 * For a throwaway shake you do not want to name, use the {@link ScreenShake} fluent dispatcher instead.
 */
public final class ScreenShakes {

    private static final Map<String, ShakeProfile> REGISTRY = new ConcurrentHashMap<>();

    private ScreenShakes() {
    }

    /**
     * Registers {@code profile} under {@code name} and returns it (so it can be stored in a constant).
     *
     * @throws IllegalStateException if that name is already taken
     */
    public static ShakeProfile register(@NotNull String name, @NotNull ShakeProfile profile) {
        if (REGISTRY.putIfAbsent(name, profile) != null) {
            throw new IllegalStateException("Screen shake already registered: " + name);
        }
        return profile;
    }

    /** @return the profile registered under {@code name}, or {@code null} if none. */
    public static @Nullable ShakeProfile get(@NotNull String name) {
        return REGISTRY.get(name);
    }

    public static void play(@NotNull ServerLevel level, @NotNull ShakeProfile profile) {
        play(level, profile, false);
    }

    public static void play(@NotNull ServerLevel level, @NotNull ShakeProfile profile, boolean replace) {
        // TAREA 14: descomentar al portar CameraShakeClientboundPacket.
        // net.darkblade.deluxelib.network.packet.CameraShakeClientboundPacket.sendAround(level, profile, replace);
    }

    public static void play(@NotNull ServerPlayer player, @NotNull ShakeProfile profile) {
        play(player, profile, false);
    }

    public static void play(@NotNull ServerPlayer player, @NotNull ShakeProfile profile, boolean replace) {
        // TAREA 14: descomentar al portar CameraShakeClientboundPacket.
        // net.darkblade.deluxelib.network.packet.CameraShakeClientboundPacket.sendTo(player, profile, replace);
    }

    /** Fires a registered shake by name. */
    public static void play(@NotNull ServerLevel level, @NotNull String name) {
        play(level, require(name));
    }

    /** Fires a registered shake by name. */
    public static void play(@NotNull ServerPlayer player, @NotNull String name) {
        play(player, require(name));
    }

    private static @NotNull ShakeProfile require(@NotNull String name) {
        ShakeProfile profile = REGISTRY.get(name);
        if (profile == null) {
            throw new IllegalArgumentException("No screen shake registered under: " + name);
        }
        return profile;
    }

}
