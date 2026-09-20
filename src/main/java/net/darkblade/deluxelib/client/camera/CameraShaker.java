package net.darkblade.deluxelib.client.camera;

import net.darkblade.deluxelib.camera.ShakeProfile;
import net.darkblade.deluxelib.mixin.client.CameraInvoker;
import net.minecraft.client.Camera;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

import java.util.ArrayDeque;

/**
 * Client-side camera shake stack. Multiple shakes coexist and their offsets are summed each frame, so a
 * stomp landing mid-charge layers cleanly on top of the charge rumble.
 *
 * <p>This type touches the live {@link Camera}, so it is strictly client-only — never reference it from
 * server logic. To trigger a shake from the server, send a
 * {@link net.darkblade.deluxelib.network.packet.CameraShakeClientboundPacket} instead.</p>
 *
 * <p>Shakes start lazily: the clock begins on the first frame they are actually sampled.</p>
 */
public final class CameraShaker {

    private static final ArrayDeque<ActiveShake> ACTIVE = new ArrayDeque<>();
    private static final long UNSTARTED = Long.MIN_VALUE;
    private static final float MAX_OFFSET = 4.0f;

    private CameraShaker() {
    }

    /** Queues a shake alongside any already running. */
    public static void play(ShakeProfile profile) {
        play(profile, false);
    }

    /**
     * Queues a shake. When {@code replace} is true, every running shake is dropped first — handy for a
     * definitive event (a boss death) that should override ambient rumble.
     */
    public static void play(ShakeProfile profile, boolean replace) {
        // Bail before queueing when the camera hook is unavailable, so ACTIVE can't grow unbounded
        // with shakes that will never be sampled or expired.
        if (profile == null) {
            return;
        }
        if (replace) {
            ACTIVE.clear();
        }
        ACTIVE.addLast(new ActiveShake(profile));
    }

    public static void clear() {
        ACTIVE.clear();
    }

    /** Applies the summed offset of every live shake to the camera for this frame, if any are active. */
    public static void applyIfPresent(Player player, Camera camera, float partialTick) {
        if (player == null || camera == null || ACTIVE.isEmpty()) {
            return;
        }

        Level level = player.level();
        ACTIVE.removeIf(shake -> shake.isExpired(level, partialTick));
        if (ACTIVE.isEmpty()) {
            return;
        }

        double dx = 0.0;
        double dy = 0.0;
        double dz = 0.0;
        for (ActiveShake shake : ACTIVE) {
            Offset offset = shake.sample(level, partialTick);
            dx += offset.x;
            dy += offset.y;
            dz += offset.z;
        }

        dx = Mth.clamp((float) dx, -MAX_OFFSET, MAX_OFFSET);
        dy = Mth.clamp((float) dy, -MAX_OFFSET, MAX_OFFSET);
        dz = Mth.clamp((float) dz, -MAX_OFFSET, MAX_OFFSET);

        // Same method and argument order the old reflective CameraAccess called.
        ((CameraInvoker) (Object) camera).deluxelib$move(dx, dy, dz);
    }

    /** One running shake, tracking its own start tick and dimension. */
    private static final class ActiveShake {

        private final ShakeProfile profile;
        private long startTick = UNSTARTED;
        private ResourceKey<Level> dimension;

        private ActiveShake(ShakeProfile profile) {
            this.profile = profile;
        }

        private void ensureStarted(Level level) {
            if (startTick == UNSTARTED) {
                startTick = level.getGameTime();
                dimension = level.dimension();
            }
        }

        /** Expires once its lifetime elapses, or immediately if the player swaps dimension. */
        private boolean isExpired(Level level, float partialTick) {
            if (level == null) {
                return true;
            }
            if (startTick == UNSTARTED) {
                return false;
            }
            if (level.dimension() != dimension) {
                return true;
            }
            float ticks = (level.getGameTime() - startTick) + partialTick;
            return ticks >= profile.durationTicks();
        }

        private Offset sample(Level level, float partialTick) {
            ensureStarted(level);
            if (level.dimension() != dimension) {
                return Offset.ZERO;
            }

            float ticks = (level.getGameTime() - startTick) + partialTick;
            float envelope = envelope(ticks);
            if (envelope <= 0.0f) {
                return Offset.ZERO;
            }

            float base = (ticks / 20.0f) * profile.frequency();
            float x = fbm(profile.seed() ^ 0xA2F1D3B4C5L, base) * profile.amplitudeX() * envelope;
            float y = fbm(profile.seed() ^ 0xC7E91F2A33L, base) * profile.amplitudeY() * envelope;
            float z = fbm(profile.seed() ^ 0x9B1C4D5E66L, base) * profile.amplitudeZ() * envelope;

            return new Offset(x, y, z);
        }

        private float envelope(float ticks) {
            float duration = profile.durationTicks();

            float fadeIn = 1.0f;
            if (profile.fadeInTicks() > 0) {
                fadeIn = Mth.clamp(ticks / (float) profile.fadeInTicks(), 0.0f, 1.0f);
            }

            float fadeOut = 1.0f;
            if (profile.fadeOutTicks() > 0) {
                fadeOut = Mth.clamp((duration - ticks) / (float) profile.fadeOutTicks(), 0.0f, 1.0f);
            }

            float raw = Mth.clamp(fadeIn * fadeOut, 0.0f, 1.0f);
            return profile.easing().interpolate(0.0f, 1.0f, raw);
        }

        /** Sum of {@code octaves} value-noise layers at growing frequency / shrinking amplitude. */
        private float fbm(long seed, float value) {
            float amp = 1.0f;
            float frequency = 1.0f;
            float sum = 0.0f;
            float norm = 0.0f;

            for (int i = 0; i < profile.octaves(); i++) {
                sum += valueNoise(seed + (i * 0x9E3779B97F4A7C15L), value * frequency) * amp;
                norm += amp;
                amp *= profile.persistence();
                frequency *= profile.lacunarity();
            }

            return norm > 0.0f ? (sum / norm) : 0.0f;
        }
    }

    private static float valueNoise(long seed, float value) {
        int i0 = Mth.floor(value);
        float f = value - i0;

        float a = hashSigned(seed + i0);
        float b = hashSigned(seed + i0 + 1);

        float smoothed = f * f * (3.0f - 2.0f * f);
        return Mth.lerp(smoothed, a, b);
    }

    /** SplitMix64-style bit mix, folded into a signed [-1, 1] float. */
    private static float hashSigned(long value) {
        long z = value;
        z ^= (z >>> 33);
        z *= 0xff51afd7ed558ccdL;
        z ^= (z >>> 33);
        z *= 0xc4ceb9fe1a85ec53L;
        z ^= (z >>> 33);

        int top24 = (int) (z >>> 40);
        float unit = top24 / (float) (1 << 24);
        return (unit * 2.0f) - 1.0f;
    }

    /** Lightweight 3-component offset; avoids allocating a Vec3 per frame. */
    private record Offset(double x, double y, double z) {
        static final Offset ZERO = new Offset(0.0, 0.0, 0.0);
    }

}
