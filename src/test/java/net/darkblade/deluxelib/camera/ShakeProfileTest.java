package net.darkblade.deluxelib.camera;

import io.netty.buffer.Unpooled;
import net.darkblade.deluxelib.math.Interpolation;
import net.darkblade.deluxelib.network.ExtendedFriendlyByteBuf;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * {@link ShakeProfile} is byte-identical between the 1.20.1 and 26.1 branches, so this suite is a
 * regression guard rather than a driver for a port.
 *
 * <p>What it pins down is the part that would fail silently in game: the profile is built on the
 * server and shipped to clients, so a mismatch between {@code encode} and {@code decode} would show
 * up as a camera shake with the wrong duration or amplitude, not as a crash.
 */
class ShakeProfileTest {

    private static ShakeProfile sample() {
        return ShakeProfile.builder()
                .durationTicks(40)
                .fadeInTicks(4)
                .fadeOutTicks(12)
                .frequency(1.5F)
                .octaves(3)
                .persistence(0.5F)
                .lacunarity(2.0F)
                .easing(Interpolation.EASE_OUT)
                .amplitude(0.3F, 0.2F, 0.1F)
                .seed(1234L)
                .build();
    }

    @Test
    void theCompactConstructorClampsEveryOutOfRangeValue() {
        ShakeProfile p = new ShakeProfile(0, -5, -1, -2.0F, 99, 5.0F, 0.1F, null,
                1.0F, 1.0F, 1.0F, 0L);

        assertEquals(1, p.durationTicks());
        assertEquals(0, p.fadeInTicks());
        assertEquals(0, p.fadeOutTicks());
        assertEquals(0.0F, p.frequency());
        assertEquals(8, p.octaves());
        assertEquals(0.99F, p.persistence());
        assertEquals(1.0F, p.lacunarity());
        assertEquals(Interpolation.SMOOTH, p.easing(), "a null easing must fall back to SMOOTH");
    }

    @Test
    void theProfileSurvivesANetworkRoundTrip() {
        ExtendedFriendlyByteBuf buf = new ExtendedFriendlyByteBuf(Unpooled.buffer());
        ShakeProfile original = sample();
        original.encode(buf);

        assertEquals(original, ShakeProfile.decode(buf));
    }

    @Test
    void theBufferIsFullyDrainedAfterDecoding() {
        ExtendedFriendlyByteBuf buf = new ExtendedFriendlyByteBuf(Unpooled.buffer());
        sample().encode(buf);
        ShakeProfile.decode(buf);

        assertEquals(0, buf.readableBytes(), "encode and decode disagree on the wire layout");
    }

    @Test
    void theBuilderDefaultsAreThemselvesValid() {
        ShakeProfile p = ShakeProfile.builder().build();

        assertEquals(p, ShakeProfile.decode(encoded(p)), "the default profile does not round-trip");
    }

    private static ExtendedFriendlyByteBuf encoded(ShakeProfile profile) {
        ExtendedFriendlyByteBuf buf = new ExtendedFriendlyByteBuf(Unpooled.buffer());
        profile.encode(buf);
        return buf;
    }
}
