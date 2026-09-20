package net.darkblade.deluxelib.entity;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Covers the hold timer in {@link MovementHysteresis} — the anti-flicker mechanism behind the
 * idle/walk crossfade.
 *
 * <p>Only the {@code tick(boolean)} overload is exercised: the position-sampling one needs a real
 * {@code Entity}. That is the right split anyway, because the sampling is a one-liner and the part
 * that can actually be got wrong is the hold, where an off-by-one shows up in game as a mob whose
 * walk clip stutters on every brief stop.
 */
class MovementHysteresisTest {

    /** Matches HOLD_TICKS in the class under test. */
    private static final int HOLD = 6;

    @Test
    void aStandingStillMobReadsAsNotMoving() {
        MovementHysteresis h = new MovementHysteresis();
        assertFalse(h.tick(false));
        assertFalse(h.tick(false));
    }

    @Test
    void movingReadsAsMovingImmediately() {
        MovementHysteresis h = new MovementHysteresis();
        assertTrue(h.tick(true));
    }

    @Test
    void theFlagHoldsForExactlySixTicksAfterMovementStops() {
        MovementHysteresis h = new MovementHysteresis();
        h.tick(true);

        for (int i = 1; i <= HOLD; i++) {
            assertTrue(h.tick(false), "the flag dropped on hold tick " + i + " of " + HOLD);
        }
        assertFalse(h.tick(false), "the flag held for longer than " + HOLD + " ticks");
    }

    @Test
    void aFreshStepReArmsTheFullHold() {
        MovementHysteresis h = new MovementHysteresis();
        h.tick(true);
        h.tick(false);
        h.tick(false);

        // One moving sample must restore the whole window, not resume the partly spent one.
        assertTrue(h.tick(true));
        for (int i = 1; i <= HOLD; i++) {
            assertTrue(h.tick(false), "the re-armed hold dropped on tick " + i);
        }
        assertFalse(h.tick(false));
    }

    @Test
    void aStutteringMobNeverFlickersToIdle() {
        // A mob that moves every other tick — the case the hold exists for.
        MovementHysteresis h = new MovementHysteresis();
        for (int i = 0; i < 200; i++) {
            boolean reading = h.tick(i % 2 == 0);
            assertTrue(reading, "flickered to idle at tick " + i);
        }
    }

    @Test
    void resetDropsTheHoldImmediately() {
        MovementHysteresis h = new MovementHysteresis();
        h.tick(true);
        h.reset();

        assertFalse(h.tick(false), "reset left the hold running");
    }
}
