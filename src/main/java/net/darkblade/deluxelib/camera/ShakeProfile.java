package net.darkblade.deluxelib.camera;

import net.darkblade.deluxelib.math.Interpolation;
import net.darkblade.deluxelib.network.ExtendedFriendlyByteBuf;
import net.minecraft.util.Mth;

/**
 * Network-friendly description of a single camera shake. Everything here is common-safe so it can be built
 * on the server and shipped to clients via {@link net.darkblade.deluxelib.network.packet.CameraShakeClientboundPacket}.
 *
 * <p>The shake is driven by fractional Brownian motion (layered value noise) rather than plain random jitter,
 * so the motion reads as an organic rumble instead of an epileptic flicker.</p>
 *
 * <p>Prefer the {@link ScreenShake} fluent dispatcher or the {@link ScreenShakes} preset registry over building
 * and routing a profile by hand.</p>
 *
 * @param durationTicks total lifetime of the shake, in ticks
 * @param fadeInTicks   ramp-up window at the start
 * @param fadeOutTicks  ramp-down window at the end
 * @param frequency     base noise speed (how fast the rumble evolves)
 * @param octaves       number of stacked noise layers (more = finer detail)
 * @param persistence   amplitude falloff per octave (lower = smoother)
 * @param lacunarity    frequency growth per octave (higher = more detail)
 * @param easing        curve applied to the fade envelope
 * @param amplitudeX    horizontal strength
 * @param amplitudeY    vertical strength
 * @param amplitudeZ    depth strength
 * @param seed          noise seed; vary it to decorrelate simultaneous shakes
 */
public record ShakeProfile(
        int durationTicks,
        int fadeInTicks,
        int fadeOutTicks,
        float frequency,
        int octaves,
        float persistence,
        float lacunarity,
        Interpolation easing,
        float amplitudeX,
        float amplitudeY,
        float amplitudeZ,
        long seed
) {

    public ShakeProfile {
        durationTicks = Math.max(1, durationTicks);
        fadeInTicks = Math.max(0, fadeInTicks);
        fadeOutTicks = Math.max(0, fadeOutTicks);

        frequency = Math.max(0.0f, frequency);

        octaves = Mth.clamp(octaves, 1, 8);
        persistence = Mth.clamp(persistence, 0.0f, 0.99f);
        lacunarity = Math.max(1.0f, lacunarity);

        easing = (easing == null) ? Interpolation.SMOOTH : easing;
    }

    public void encode(ExtendedFriendlyByteBuf buf) {
        buf.writeVarInt(durationTicks);
        buf.writeVarInt(fadeInTicks);
        buf.writeVarInt(fadeOutTicks);

        buf.writeFloat(frequency);

        buf.writeByte(octaves);
        buf.writeFloat(persistence);
        buf.writeFloat(lacunarity);

        buf.writeByte(easing.ordinal());

        buf.writeFloat(amplitudeX);
        buf.writeFloat(amplitudeY);
        buf.writeFloat(amplitudeZ);

        buf.writeLong(seed);
    }

    public static ShakeProfile decode(ExtendedFriendlyByteBuf buf) {
        int duration = buf.readVarInt();
        int fadeIn = buf.readVarInt();
        int fadeOut = buf.readVarInt();

        float frequency = buf.readFloat();

        int octaves = buf.readByte();
        float persistence = buf.readFloat();
        float lacunarity = buf.readFloat();

        Interpolation easing = interpolationById(buf.readByte());

        float amplitudeX = buf.readFloat();
        float amplitudeY = buf.readFloat();
        float amplitudeZ = buf.readFloat();

        long seed = buf.readLong();

        return new ShakeProfile(duration, fadeIn, fadeOut, frequency, octaves, persistence, lacunarity, easing, amplitudeX, amplitudeY, amplitudeZ, seed);
    }

    private static Interpolation interpolationById(int ordinal) {
        Interpolation[] values = Interpolation.values();
        return (ordinal >= 0 && ordinal < values.length) ? values[ordinal] : Interpolation.SMOOTH;
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {

        private int durationTicks = 20;
        private int fadeInTicks = 0;
        private int fadeOutTicks = 0;

        private float frequency = 10f;
        private int octaves = 3;
        private float persistence = 0.55f;
        private float lacunarity = 2f;

        private Interpolation easing = Interpolation.LINEAR;

        private float amplitudeX = 0.2f;
        private float amplitudeY = 0.2f;
        private float amplitudeZ = 0.2f;

        private long seed = 1L;

        public Builder durationTicks(int value) {
            this.durationTicks = value;
            return this;
        }

        public Builder fadeInTicks(int value) {
            this.fadeInTicks = value;
            return this;
        }

        public Builder fadeOutTicks(int value) {
            this.fadeOutTicks = value;
            return this;
        }

        public Builder frequency(float value) {
            this.frequency = value;
            return this;
        }

        public Builder octaves(int value) {
            this.octaves = value;
            return this;
        }

        public Builder persistence(float value) {
            this.persistence = value;
            return this;
        }

        public Builder lacunarity(float value) {
            this.lacunarity = value;
            return this;
        }

        public Builder easing(Interpolation easing) {
            this.easing = easing;
            return this;
        }

        public Builder amplitude(float x, float y, float z) {
            this.amplitudeX = x;
            this.amplitudeY = y;
            this.amplitudeZ = z;
            return this;
        }

        public Builder amplitude(float uniform) {
            return amplitude(uniform, uniform, uniform);
        }

        public Builder seed(long value) {
            this.seed = value;
            return this;
        }

        public ShakeProfile build() {
            return new ShakeProfile(
                    durationTicks,
                    fadeInTicks,
                    fadeOutTicks,
                    frequency,
                    octaves,
                    persistence,
                    lacunarity,
                    easing,
                    amplitudeX,
                    amplitudeY,
                    amplitudeZ,
                    seed
            );
        }

    }

}
