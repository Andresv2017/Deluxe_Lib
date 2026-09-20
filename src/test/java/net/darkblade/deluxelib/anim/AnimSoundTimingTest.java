package net.darkblade.deluxelib.anim;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins down {@link BaseAnimation#firesAt} — the arithmetic that decides which server tick an
 * authored sound frame lands on.
 *
 * <p>This is the one genuinely fragile piece of the sound system. Its javadoc records that an
 * earlier version double-fired at cycle boundaries because the window bounds were derived from a
 * wrapped phase and disagreed by a float epsilon, and that the bug was found by simulating 6000
 * ticks at 1.2x. That simulation is written out here so the regression cannot come back silently:
 * a double-fired sound is not a crash, it is a mob that sounds slightly wrong.
 */
class AnimSoundTimingTest {

    /** Cycle indices on which {@code frame} fired across {@code ticks} ticks of playback. */
    private static List<Long> firedCycles(int ticks, float speed, int duration, float frame,
                                          boolean once, boolean repeats) {
        List<Long> cycles = new ArrayList<>();
        for (int t = 0; t < ticks; t++) {
            if (BaseAnimation.firesAt(t, speed, duration, frame, once, repeats)) {
                cycles.add(BaseAnimation.cycleOf(frame, (double) t * speed, duration));
            }
        }
        return cycles;
    }

    /**
     * The invariant that actually matters: no cycle may fire twice.
     *
     * <p>Deliberately not "every cycle fires exactly once". When {@code playbackSpeed} exceeds
     * {@code durationTicks} a single tick window spans more than one whole cycle, and the clip
     * legitimately skips some — a sound cannot play 1.37 times in one tick. Skipping is physics;
     * double-firing is the bug. Asserting the stronger property fails on degenerate one-tick clips
     * for a reason that is not a defect.
     */
    private static void assertNoCycleFiredTwice(List<Long> cycles, String what) {
        assertFalse(cycles.isEmpty(), what + ": never fired at all");
        for (int i = 1; i < cycles.size(); i++) {
            assertTrue(cycles.get(i) > cycles.get(i - 1),
                    what + ": cycle " + cycles.get(i) + " fired again after " + cycles.get(i - 1)
                            + " at index " + i);
        }
    }

    /** The stronger property, valid only while a tick cannot step over a whole cycle. */
    private static void assertEveryCycleFiredExactlyOnce(List<Long> cycles, String what) {
        assertNoCycleFiredTwice(cycles, what);
        for (int i = 0; i < cycles.size(); i++) {
            assertEquals((long) i, cycles.get(i),
                    what + ": expected cycle " + i + " but fired " + cycles.get(i));
        }
    }

    @Test
    void atNormalSpeedTheSoundFiresExactlyOncePerCycle() {
        assertEveryCycleFiredExactlyOnce(
                firedCycles(6000, 1.0F, 40, 7.0F, false, true), "1.0x");
    }

    /** The exact configuration the javadoc says exposed the double-fire. */
    @Test
    void aboveNormalSpeedNoCycleFiresTwice() {
        assertEveryCycleFiredExactlyOnce(
                firedCycles(6000, 1.2F, 40, 7.0F, false, true), "1.2x");
    }

    @Test
    void belowNormalSpeedTheLingeringClockStillFiresOnlyOnce() {
        assertEveryCycleFiredExactlyOnce(
                firedCycles(6000, 0.5F, 40, 7.0F, false, true), "0.5x");
    }

    @Test
    void awkwardSpeedsAndDurationsStillPartitionCleanly() {
        float[] speeds = {0.33F, 0.75F, 1.0F, 1.37F, 2.0F, 3.5F};
        int[] durations = {1, 3, 17, 40, 97};
        float[] frames = {0.0F, 0.5F, 3.5F};

        for (float speed : speeds) {
            for (int duration : durations) {
                for (float frame : frames) {
                    if (frame >= duration) {
                        continue;
                    }
                    List<Long> fired = firedCycles(2000, speed, duration, frame, false, true);
                    String what = "speed=" + speed + " duration=" + duration + " frame=" + frame;
                    // Always: never twice. Additionally, whenever a tick cannot step over a whole
                    // cycle, nothing may be skipped either.
                    assertNoCycleFiredTwice(fired, what);
                    if (speed <= duration) {
                        assertEveryCycleFiredExactlyOnce(fired, what);
                    }
                }
            }
        }
    }

    @Test
    void aFractionalFrameLandsOnTheTickThatStraddlesIt() {
        // At 1x, frame 3.5 sits inside the window [3, 4): the tick with elapsedTicks == 3.
        assertTrue(BaseAnimation.firesAt(3, 1.0F, 40, 3.5F, false, true));
        assertFalse(BaseAnimation.firesAt(2, 1.0F, 40, 3.5F, false, true));
        assertFalse(BaseAnimation.firesAt(4, 1.0F, 40, 3.5F, false, true));
    }

    @Test
    void aOnceSoundOnALoopingClipFiresOnlyInTheFirstCycle() {
        assertEquals(List.of(0L), firedCycles(6000, 1.2F, 40, 7.0F, true, true));
    }

    @Test
    void aPlayOnceClipIsHeldToItsFirstVisualCycleEvenAboveNormalSpeed() {
        // Above 1x the visual clock wraps while the logical clip is still running its full
        // duration; without the clamp the sound fires again on that phantom second pass.
        assertEquals(List.of(0L), firedCycles(6000, 1.2F, 40, 7.0F, false, false));
    }

    @Test
    void aClipWithNoDurationNeverFires() {
        assertTrue(firedCycles(100, 1.0F, 0, 0.0F, false, true).isEmpty());
        assertTrue(firedCycles(100, 1.0F, -5, 0.0F, false, true).isEmpty());
    }

    @Test
    void cycleOfClampsAFrameStillAheadOfTheClockToTheFirstCycle() {
        assertEquals(0L, BaseAnimation.cycleOf(30.0F, 0.0, 40));
        assertEquals(0L, BaseAnimation.cycleOf(30.0F, 12.5, 40));
        assertEquals(1L, BaseAnimation.cycleOf(30.0F, 45.0, 40));
    }

    // Deliberately absent: a test asserting that the "naive wrapped-phase" derivation the
    // firesAt javadoc warns about really does double-fire. Reconstructing that version from the
    // prose was guesswork, and the guess did not reproduce the failure -- so the test asserted
    // something about a hypothetical implementation rather than about this one. The invariants
    // above cover the behaviour that matters; the warning in the javadoc stays as history.
}
