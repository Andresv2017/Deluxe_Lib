package net.darkblade.deluxelib.math;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link Interpolation} is byte-identical between the 1.20.1 and 26.1 branches, so this suite has
 * no red phase: it is a regression guard over the four easing curves, not a driver for a port.
 */
class InterpolationTest {

    private static final float EPS = 1.0E-5F;

    @Test
    void everyCurveHitsBothEndpointsExactly() {
        for (Interpolation i : Interpolation.values()) {
            assertEquals(2.0F, i.interpolate(2.0F, 8.0F, 0.0F), EPS, i + " does not start at start");
            assertEquals(8.0F, i.interpolate(2.0F, 8.0F, 1.0F), EPS, i + " does not end at end");
        }
    }

    @Test
    void linearIsExactlyProportional() {
        assertEquals(5.0F, Interpolation.LINEAR.interpolate(2.0F, 8.0F, 0.5F), EPS);
        assertEquals(3.5F, Interpolation.LINEAR.interpolate(2.0F, 8.0F, 0.25F), EPS);
    }

    @Test
    void smoothLandsOnTheMidpointAtHalfAlpha() {
        assertEquals(5.0F, Interpolation.SMOOTH.interpolate(2.0F, 8.0F, 0.5F), EPS);
    }

    @Test
    void easeInStartsSlowerThanLinearAndEaseOutStartsFaster() {
        float a = 0.25F;
        assertTrue(Interpolation.EASE_IN.interpolate(0.0F, 1.0F, a)
                 < Interpolation.LINEAR.interpolate(0.0F, 1.0F, a));
        assertTrue(Interpolation.EASE_OUT.interpolate(0.0F, 1.0F, a)
                 > Interpolation.LINEAR.interpolate(0.0F, 1.0F, a));
    }

    @Test
    void serializedNamesAreLowercase() {
        assertEquals("linear", Interpolation.LINEAR.getSerializedName());
        assertEquals("ease_in", Interpolation.EASE_IN.getSerializedName());
    }
}
