package net.darkblade.deluxelib.math;

import com.mojang.serialization.Codec;
import net.minecraft.util.StringRepresentable;
import org.jetbrains.annotations.NotNull;

import java.util.Locale;

public enum Interpolation implements StringRepresentable {
    LINEAR {
        @Override
        public float interpolate(float start, float end, float alpha) {
            return start + (end - start) * alpha;
        }
    },
    SMOOTH {
        @Override
        public float interpolate(float start, float end, float alpha) {
            float t = alpha * alpha * alpha * (alpha * (alpha * 6 - 15) + 10);
            return start + (end - start) * t;
        }
    },
    EASE_IN {
        @Override
        public float interpolate(float start, float end, float alpha) {
            float t = alpha * alpha;
            return start + (end - start) * t;
        }
    },
    EASE_OUT {
        @Override
        public float interpolate(float start, float end, float alpha) {
            float t = 1 - (1 - alpha) * (1 - alpha);
            return start + (end - start) * t;
        }
    };

    public static final Codec<Interpolation> CODEC = StringRepresentable.fromEnum(Interpolation::values);

    @Override
    public @NotNull String getSerializedName() {
        return this.name().toLowerCase(Locale.ROOT);
    }

    public abstract float interpolate(float start, float end, float alpha);
}
