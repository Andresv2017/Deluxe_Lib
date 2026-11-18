package net.darkblade.deluxelib.entity;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FlightTiltTest {
    /** Time 0 switches the idle sway off, so the tests see only the response to the flight. */
    private static final float NO_SWAY = 0.0F;

    private static void fly(FlightTilt tilt, int ticks, double climb, double speed, float yawPerTick,
                            float pitchAuthority) {
        for (int i = 0; i < ticks; i++) {
            tilt.tick(0.0D, climb, speed, yawPerTick, true, pitchAuthority,
                    FlightTilt.CRUISE_MAX_PITCH, NO_SWAY);
        }
    }

    @Test
    void straightAndLevelFlightHasNoTilt() {
        FlightTilt tilt = new FlightTilt();
        fly(tilt, 100, 0.0D, 0.3D, 0.0F, 1.0F);
        assertEquals(0.0F, tilt.roll(1.0F), 0.01F);
        assertEquals(0.0F, tilt.pitch(1.0F), 0.01F);
    }

    @Test
    void banksIntoATurnWithoutSaturating() {
        FlightTilt tilt = new FlightTilt();
        fly(tilt, 100, 0.0D, 0.5D, 2.86F, 1.0F);
        // The theft circle: a clear lean into it, still short of the limit. Same sign as
        // DeluxeLib: minus the yaw.
        assertTrue(tilt.roll(1.0F) < -25.0F, "roll " + tilt.roll(1.0F));
        assertTrue(tilt.roll(1.0F) > -FlightTilt.MAX_ROLL + 5.0F, "roll " + tilt.roll(1.0F));
    }

    @Test
    void aGentleTurnBanksLessThanASharpOne() {
        FlightTilt gentle = new FlightTilt();
        FlightTilt sharp = new FlightTilt();
        fly(gentle, 100, 0.0D, 0.3D, 1.0F, 1.0F);
        fly(sharp, 100, 0.0D, 0.3D, 6.0F, 1.0F);
        assertTrue(Math.abs(gentle.roll(1.0F)) < Math.abs(sharp.roll(1.0F)) * 0.5F);
    }

    @Test
    void theSameTurnBanksMoreAtSpeed() {
        FlightTilt slow = new FlightTilt();
        FlightTilt fast = new FlightTilt();
        fly(slow, 100, 0.0D, 0.2D, 3.0F, 1.0F);
        fly(fast, 100, 0.0D, 0.6D, 3.0F, 1.0F);
        assertTrue(Math.abs(fast.roll(1.0F)) > Math.abs(slow.roll(1.0F)) * 1.5F);
    }

    @Test
    void theHardestTurnSettlesAtTheLimitAndOnlyBrieflyPassesIt() {
        FlightTilt tilt = new FlightTilt();
        float worst = 0.0F;
        for (int i = 0; i < 200; i++) {
            fly(tilt, 1, 0.0D, 1.3D, 8.0F, 1.0F);
            worst = Math.max(worst, Math.abs(tilt.roll(1.0F)));
        }
        assertTrue(Math.abs(tilt.roll(1.0F)) <= FlightTilt.MAX_ROLL + 0.01F, "settled " + tilt.roll(1.0F));
        assertTrue(worst <= FlightTilt.MAX_ROLL * 1.2F, "worst " + worst);
    }

    @Test
    void itOvershootsATurnAndSettlesLikeASpring() {
        FlightTilt tilt = new FlightTilt();
        float peak = 0.0F;
        for (int i = 0; i < 200; i++) {
            fly(tilt, 1, 0.0D, 0.4D, 3.0F, 1.0F);
            peak = Math.max(peak, Math.abs(tilt.roll(1.0F)));
        }
        float settled = Math.abs(tilt.roll(1.0F));
        assertTrue(peak > settled * 1.06F, "peak " + peak + " settled " + settled);
        assertTrue(peak < settled * 1.35F, "peak " + peak + " settled " + settled);
    }

    @Test
    void noPitchWhileTheClipAlreadyHoldsTheAttitude() {
        FlightTilt tilt = new FlightTilt();
        // A dive: the dive clip is already 60 degrees nose down.
        fly(tilt, 60, -1.12D, 0.65D, 0.0F, 0.0F);
        assertEquals(0.0F, tilt.pitch(1.0F), 0.5F);
    }

    @Test
    void inCruiseItNosesUpWhenClimbingAndDownWhenSinking() {
        FlightTilt up = new FlightTilt();
        FlightTilt down = new FlightTilt();
        fly(up, 80, 0.15D, 0.3D, 0.0F, 1.0F);
        fly(down, 80, -0.15D, 0.3D, 0.0F, 1.0F);
        assertTrue(up.pitch(1.0F) > 15.0F && up.pitch(1.0F) <= FlightTilt.CRUISE_MAX_PITCH + 1.0F);
        assertTrue(down.pitch(1.0F) < -15.0F);
    }

    @Test
    void backOnTheGroundItSettlesLevel() {
        FlightTilt tilt = new FlightTilt();
        fly(tilt, 60, 0.1D, 0.5D, 5.0F, 1.0F);
        for (int i = 0; i < 80; i++) {
            tilt.tick(0.0D, 0.0D, 0.0D, 0.0F, false, 0.0F, FlightTilt.CRUISE_MAX_PITCH, NO_SWAY);
        }
        assertEquals(0.0F, tilt.roll(1.0F), 0.5F);
        assertEquals(0.0F, tilt.pitch(1.0F), 0.5F);
    }

    @Test
    void theTailAndWingsTrailTheBodyOnlyWhileTheBankChanges() {
        FlightTilt tilt = new FlightTilt();
        fly(tilt, 6, 0.0D, 0.5D, 5.0F, 1.0F);
        float rollingIn = Math.abs(tilt.rollLag(1.0F));
        fly(tilt, 200, 0.0D, 0.5D, 5.0F, 1.0F);
        float steady = Math.abs(tilt.rollLag(1.0F));
        assertTrue(rollingIn > 1.0F, "rolling in " + rollingIn);
        assertEquals(0.0F, steady, 0.2F);
    }

    @Test
    void theHeadLooksIntoTheTurn() {
        FlightTilt right = new FlightTilt();
        fly(right, 60, 0.0D, 0.4D, 3.0F, 1.0F);
        assertTrue(right.look(1.0F) > 8.0F, "look " + right.look(1.0F));
        assertTrue(right.look(1.0F) <= FlightTilt.MAX_LOOK);
    }

    @Test
    void straightFlightSwaysALittleInsteadOfFlyingLikeABoard() {
        FlightTilt tilt = new FlightTilt();
        float widest = 0.0F;
        for (int i = 0; i < 200; i++) {
            tilt.tick(0.0D, 0.0D, 0.3D, 0.0F, true, 1.0F, FlightTilt.CRUISE_MAX_PITCH, i);
            widest = Math.max(widest, Math.abs(tilt.roll(1.0F)));
        }
        assertTrue(widest > 2.5F && widest < 6.0F, "widest " + widest);
    }

    @Test
    void speedingUpDipsTheNoseAndBrakingLiftsIt() {
        FlightTilt faster = new FlightTilt();
        FlightTilt slower = new FlightTilt();
        fly(faster, 40, 0.0D, 0.2D, 0.0F, 1.0F);
        fly(slower, 40, 0.0D, 0.8D, 0.0F, 1.0F);
        float lowestNose = 0.0F;
        float highestNose = 0.0F;
        for (int i = 0; i < 12; i++) {
            fly(faster, 1, 0.0D, 0.2D + 0.05D * (i + 1), 0.0F, 1.0F);
            fly(slower, 1, 0.0D, 0.8D - 0.05D * (i + 1), 0.0F, 1.0F);
            lowestNose = Math.min(lowestNose, faster.pitch(1.0F));
            highestNose = Math.max(highestNose, slower.pitch(1.0F));
        }
        assertTrue(lowestNose < -3.0F, "lowest " + lowestNose);
        assertTrue(highestNose > 3.0F, "highest " + highestNose);
    }

    @Test
    void theClipStillOwnsThePitchWhileSpeedingUp() {
        FlightTilt tilt = new FlightTilt();
        for (int i = 0; i < 30; i++) {
            fly(tilt, 1, 0.0D, 0.2D + 0.04D * i, 0.0F, 0.0F);
        }
        assertEquals(0.0F, tilt.pitch(1.0F), 0.5F);
    }

    @Test
    void theLandingFlareLiftsTheNosePastTheCruiseLimitUnlessTheClipOwnsThePitch() {
        FlightTilt flare = new FlightTilt();
        FlightTilt clipFlare = new FlightTilt();
        for (int i = 0; i < 80; i++) {
            flare.tick(0.0D, 0.3D, 0.3D, 0.0F, true, 1.0F, FlightTilt.CRUISE_MAX_PITCH, 12.0F, NO_SWAY);
            clipFlare.tick(0.0D, 0.3D, 0.3D, 0.0F, true, 0.0F, FlightTilt.CRUISE_MAX_PITCH, 12.0F, NO_SWAY);
        }
        assertTrue(flare.pitch(1.0F) > FlightTilt.CRUISE_MAX_PITCH + 5.0F, "flare " + flare.pitch(1.0F));
        assertEquals(0.0F, clipFlare.pitch(1.0F), 0.5F);
    }

    @Test
    void risingStraightUpAfterATakeoffDoesNotThrowTheNoseBack() {
        // The arpy: a take_off clip with the tilt off, rising 0.08 a tick with no forward speed,
        // then cruise flight takes over while it is still rising.
        FlightTilt tilt = new FlightTilt();
        for (int i = 0; i < 30; i++) {
            tilt.tick(0.0D, 0.08D, 0.0D, 0.0F, false, 1.0F, FlightTilt.CRUISE_MAX_PITCH, NO_SWAY);
        }
        float highest = 0.0F;
        for (int i = 0; i < 40; i++) {
            tilt.tick(0.0D, 0.08D, 0.01D, 0.0F, true, 1.0F, FlightTilt.CRUISE_MAX_PITCH, NO_SWAY);
            highest = Math.max(highest, tilt.pitch(1.0F));
        }
        assertTrue(highest < 5.0F, "highest " + highest);
    }

    @Test
    void hoveringWithALittleBobStaysLevel() {
        FlightTilt tilt = new FlightTilt();
        float widest = 0.0F;
        for (int i = 0; i < 120; i++) {
            tilt.tick(0.0D, 0.03D * Math.sin(i * 0.2D), 0.0D, 0.0F, true, 1.0F,
                    FlightTilt.CRUISE_MAX_PITCH, NO_SWAY);
            widest = Math.max(widest, Math.abs(tilt.pitch(1.0F)));
        }
        assertTrue(widest < 3.0F, "widest " + widest);
    }

    @Test
    void theClimbAngleComesBackAsItPicksUpSpeed() {
        FlightTilt tilt = new FlightTilt();
        fly(tilt, 80, 0.1D, 0.2D, 0.0F, 1.0F);
        assertTrue(tilt.pitch(1.0F) > 20.0F, "pitch " + tilt.pitch(1.0F));
    }

    @Test
    void aLowerMaxRollKeepsAFastRiddenTurnShallow() {
        // The ridden pegasus: 7 degrees a tick at 0.5 blocks a tick, limited to 25.
        FlightTilt tilt = new FlightTilt();
        float worst = 0.0F;
        for (int i = 0; i < 200; i++) {
            tilt.tick(0.0D, 0.0D, 0.5D, 7.0F, true, 1.0F, FlightTilt.CRUISE_MAX_PITCH, 0.0F, 25.0F, NO_SWAY);
            worst = Math.max(worst, Math.abs(tilt.roll(1.0F)));
        }
        assertTrue(Math.abs(tilt.roll(1.0F)) <= 25.01F, "settled " + tilt.roll(1.0F));
        assertTrue(Math.abs(tilt.roll(1.0F)) > 20.0F, "settled " + tilt.roll(1.0F));
        assertTrue(worst <= 25.0F * 1.2F, "worst " + worst);
    }

    @Test
    void noMaxRollMeansNoBankButStillTheSway() {
        FlightTilt tilt = new FlightTilt();
        float widest = 0.0F;
        for (int i = 0; i < 200; i++) {
            tilt.tick(0.0D, 0.0D, 0.5D, 7.0F, true, 1.0F, FlightTilt.CRUISE_MAX_PITCH, 0.0F, 0.0F, i);
            widest = Math.max(widest, Math.abs(tilt.roll(1.0F)));
        }
        assertTrue(widest > 1.0F && widest < 6.0F, "widest " + widest);
    }

    @Test
    void partialTicksInterpolateBetweenTwoTicks() {
        FlightTilt tilt = new FlightTilt();
        fly(tilt, 10, 0.0D, 0.5D, 5.0F, 1.0F);
        float before = tilt.roll(0.0F);
        float after = tilt.roll(1.0F);
        assertEquals((before + after) / 2.0F, tilt.roll(0.5F), 0.001F);
    }
}
