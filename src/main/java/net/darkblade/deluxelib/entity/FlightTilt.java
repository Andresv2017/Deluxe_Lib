package net.darkblade.deluxelib.entity;

/**
 * How a flying creature leans in the air: spring-driven pitch and roll, plus two signals for
 * secondary motion. {@link AbstractFlyingEntity} ticks one on the client and mirrors it into
 * {@code flightPitch}/{@code flightRoll}; models read {@link #rollLag} and {@link #look} from
 * {@link AbstractFlyingEntity#flightTilt()}.
 *
 * <p>It replaces a tilt that looked stiff, for five reasons this class answers:
 * <ul>
 *   <li>The bank was the turn rate times a big gain, hard-clamped, and navigation always turns
 *   at its cap, so it was either level or slammed over. Here the bank grows with turn rate times
 *   speed, as in a real coordinated turn, and saturates softly.</li>
 *   <li>It followed its target through a plain lerp, which has no inertia. Here pitch and roll
 *   are springs: they lag a little going in, overshoot slightly and settle.</li>
 *   <li>Straight flight was exactly level. Here it sways, and the nose dips as it speeds up and
 *   lifts as it brakes.</li>
 *   <li>The pitch was added on top of clips that already hold the body's attitude (a dive, a
 *   climb, takeoff and landing). The caller says how much say the pitch has.</li>
 *   <li>The whole model turned as one block. {@link #rollLag} and {@link #look} feed the head,
 *   wings and tail so they answer the turn on their own (see
 *   {@code net.darkblade.deluxelib.client.model.PartLevelling}).</li>
 * </ul>
 *
 * <p>It runs from what the client sees of the flight: per-tick position and yaw changes
 * (deltaMovement is not synced for mobs). Pure arithmetic, so that the feel can be tuned and
 * tested without the game. First tuned on Wild Bond's cormorant.
 */
public final class FlightTilt {
    /**
     * The steepest bank it settles at, however hard the turn. Rolling in, the spring may pass
     * it by a few degrees for a moment. Degrees.
     */
    public static final float MAX_ROLL = 50.0F;
    /** Degrees of bank per (degree per tick of turn x block per tick of speed), before the soft limit. */
    static final float ROLL_GAIN = 26.0F;
    /** However much the spring swings, the bank stops this far past the limit: only the hardest turns reach it. */
    private static final float ROLL_CEILING_FACTOR = 1.15F;
    /** The steepest it noses up or down along its path in normal flight. Degrees. */
    public static final float CRUISE_MAX_PITCH = 35.0F;
    /** How far the head turns into a turn. Degrees. */
    public static final float MAX_LOOK = 28.0F;
    static final float LOOK_GAIN = 5.0F;

    /**
     * Degrees of nose-down per block per tick of speed gained in a tick: it dips as it
     * speeds up and flares as it brakes, the way a bird pitches with each change of pace.
     */
    static final float ACCEL_PITCH_GAIN = 220.0F;
    static final float MAX_ACCEL_PITCH = 14.0F;
    private static final float ACCEL_FOLLOW = 0.25F;

    // Springs, per tick. Damping ratio = damping / (2 * sqrt(stiffness)): about 0.42 for the
    // roll and 0.73 for the pitch. The roll's is that low because its input already arrives
    // smoothed: it swings visibly past a turn's bank before settling, and in the hardest turn
    // only passes the limit by a few degrees for a moment.
    private static final float ROLL_STIFFNESS = 0.08F;
    private static final float ROLL_DAMPING = 0.24F;
    private static final float PITCH_STIFFNESS = 0.06F;
    private static final float PITCH_DAMPING = 0.36F;

    /** How fast the trailing parts (wings, tail) catch up with the body's bank, per tick. */
    private static final float TRAIL = 0.12F;
    private static final float LOOK_FOLLOW = 0.15F;

    // The server's position arrives every 3 ticks and its yaw as a byte: these smooth that out.
    private static final float SPEED_FOLLOW = 0.3F;
    private static final float TURN_FOLLOW = 0.3F;
    /** Slower than the rest: navigation climbs and sinks in steps, which read as nodding. */
    private static final float CLIMB_FOLLOW = 0.12F;
    /** Below this horizontal speed the climb angle is measured against this, not against 0. */
    private static final float MIN_FORWARD_SPEED = 0.08F;
    /**
     * Between these horizontal speeds (blocks per tick) the climb angle fades in. Rising
     * straight up out of a takeoff or bobbing in a hover is not flying along a path: measured
     * as one, a 0.08 climb with no forward speed read as 45 degrees and threw the nose back to
     * the limit the moment the takeoff clip let go.
     */
    private static final float PATH_FADE_START = 0.04F;
    private static final float PATH_FADE_FULL = 0.15F;

    // Idle sway in straight flight: a slow roll and a slightly faster nod, a couple of degrees.
    private static final float SWAY_ROLL = 3.5F;
    private static final float SWAY_ROLL_RATE = 0.098F;
    private static final float SWAY_PITCH = 2.5F;
    private static final float SWAY_PITCH_RATE = 0.15F;

    private float pitch;
    private float prevPitch;
    private float pitchSpeed;
    private float roll;
    private float prevRoll;
    private float rollSpeed;
    private float trailingRoll;
    private float prevTrailingRoll;
    private float look;
    private float prevLook;

    private float turnRate;
    private float forwardSpeed;
    private float climbSpeed;
    private float acceleration;

    // The last tick's inputs and targets, kept only so they can be read back (FlightTiltProbe).
    private float lastYawDelta;
    private float lastMaxRoll = MAX_ROLL;
    private boolean lastAirborne;
    private float lastPitchAuthority;
    private float lastMaxPitch;
    private float lastExtraPitch;
    private float lastPathWeight;
    private float lastTargetPitch;
    private float lastTargetRoll;

    /** {@link #tick(double, double, double, float, boolean, float, float, float, float)} with no extra pitch. */
    public void tick(double dx, double dy, double dz, float yawDelta, boolean airborne,
                     float pitchAuthority, float maxPitch, float time) {
        tick(dx, dy, dz, yawDelta, airborne, pitchAuthority, maxPitch, 0.0F, time);
    }

    /**
     * One client tick.
     *
     * @param dx,dy,dz        how far it moved this tick, in blocks
     * @param yawDelta        how much its yaw changed this tick, in degrees
     * @param airborne        false on the ground, riding or dead: everything eases to level
     * @param pitchAuthority  0 while the playing clip already holds the body's attitude, 1 when
     *                        the body should follow the path
     * @param maxPitch        the steepest pitch the path may give it now, in degrees
     * @param extraPitch      nose-up added on top of the path's pitch, past {@code maxPitch}
     *                        (the landing flare), and scaled by {@code pitchAuthority}. Degrees
     * @param time            a tick count, for the idle sway; 0 leaves the sway out
     */
    public void tick(double dx, double dy, double dz, float yawDelta, boolean airborne,
                     float pitchAuthority, float maxPitch, float extraPitch, float time) {
        tick(dx, dy, dz, yawDelta, airborne, pitchAuthority, maxPitch, extraPitch, MAX_ROLL, time);
    }

    /**
     * One client tick, with every input.
     *
     * @param maxRoll the bank it settles at in the hardest turn, degrees ({@link #MAX_ROLL} for
     *                a bird). The rest as in
     *                {@link #tick(double, double, double, float, boolean, float, float, float, float)}
     */
    public void tick(double dx, double dy, double dz, float yawDelta, boolean airborne,
                     float pitchAuthority, float maxPitch, float extraPitch, float maxRoll, float time) {
        this.lastYawDelta = yawDelta;
        this.lastMaxRoll = maxRoll;
        this.prevPitch = this.pitch;
        this.prevRoll = this.roll;
        this.prevTrailingRoll = this.trailingRoll;
        this.prevLook = this.look;

        float targetPitch = 0.0F;
        float targetRoll = 0.0F;
        float targetLook = 0.0F;
        float alongPath = 0.0F;
        if (airborne) {
            float previousSpeed = this.forwardSpeed;
            this.forwardSpeed = lerp(SPEED_FOLLOW, this.forwardSpeed, (float) Math.sqrt(dx * dx + dz * dz));
            this.acceleration = lerp(ACCEL_FOLLOW, this.acceleration, this.forwardSpeed - previousSpeed);
            this.climbSpeed = lerp(CLIMB_FOLLOW, this.climbSpeed, (float) dy);
            this.turnRate = lerp(TURN_FOLLOW, this.turnRate, yawDelta);

            float bank = -this.turnRate * this.forwardSpeed * ROLL_GAIN;
            targetRoll = (maxRoll > 0.0F ? maxRoll * (float) Math.tanh(bank / maxRoll) : 0.0F)
                    + SWAY_ROLL * (float) Math.sin(time * SWAY_ROLL_RATE);

            alongPath = smoothstep((this.forwardSpeed - PATH_FADE_START) / (PATH_FADE_FULL - PATH_FADE_START));
            float climbAngle = alongPath * (float) Math.toDegrees(Math.atan2(this.climbSpeed,
                    Math.max(this.forwardSpeed, MIN_FORWARD_SPEED)));
            float accelPitch = clamp(-this.acceleration * ACCEL_PITCH_GAIN, -MAX_ACCEL_PITCH, MAX_ACCEL_PITCH);
            targetPitch = pitchAuthority * (clamp(climbAngle + accelPitch, -maxPitch, maxPitch)
                    + extraPitch
                    + SWAY_PITCH * (float) Math.sin(time * SWAY_PITCH_RATE));

            targetLook = clamp(this.turnRate * LOOK_GAIN, -MAX_LOOK, MAX_LOOK);
        } else {
            this.turnRate = 0.0F;
            this.forwardSpeed = 0.0F;
            this.climbSpeed = 0.0F;
            this.acceleration = 0.0F;
        }
        this.lastAirborne = airborne;
        this.lastPitchAuthority = pitchAuthority;
        this.lastMaxPitch = maxPitch;
        this.lastExtraPitch = extraPitch;
        this.lastPathWeight = alongPath;
        this.lastTargetPitch = targetPitch;
        this.lastTargetRoll = targetRoll;

        this.rollSpeed += (targetRoll - this.roll) * ROLL_STIFFNESS - this.rollSpeed * ROLL_DAMPING;
        this.roll += this.rollSpeed;
        // At least the sway, so that a creature told not to bank still sways a little.
        float rollCeiling = Math.max(maxRoll * ROLL_CEILING_FACTOR, SWAY_ROLL);
        if (Math.abs(this.roll) > rollCeiling) {
            this.roll = Math.copySign(rollCeiling, this.roll);
            this.rollSpeed = 0.0F;
        }
        this.pitchSpeed += (targetPitch - this.pitch) * PITCH_STIFFNESS - this.pitchSpeed * PITCH_DAMPING;
        this.pitch += this.pitchSpeed;

        this.trailingRoll = lerp(TRAIL, this.trailingRoll, this.roll);
        this.look = lerp(LOOK_FOLLOW, this.look, targetLook);
    }

    /** Nose up is positive. Degrees. */
    public float pitch(float partialTick) {
        return lerp(partialTick, this.prevPitch, this.pitch);
    }

    /** Same sign as {@code AbstractFlyingEntity#flightRoll}: negative while its yaw grows. Degrees. */
    public float roll(float partialTick) {
        return lerp(partialTick, this.prevRoll, this.roll);
    }

    /**
     * How far the body's bank is ahead of the parts that trail it. Not zero only while the
     * bank is changing: rolling into a turn, or out of it. Degrees.
     */
    public float rollLag(float partialTick) {
        return roll(partialTick) - lerp(partialTick, this.prevTrailingRoll, this.trailingRoll);
    }

    /** How far the head turns toward where it is turning; positive while its yaw grows. Degrees. */
    public float look(float partialTick) {
        return lerp(partialTick, this.prevLook, this.look);
    }

    // -----------------------------------------------------------------------
    // Read-only state of the last tick, for measuring (FlightTiltProbe). Not for driving visuals.
    // -----------------------------------------------------------------------
    /** Smoothed yaw change, degrees per tick. */
    public float turnRate() { return this.turnRate; }
    /** Smoothed horizontal speed, blocks per tick. */
    public float forwardSpeed() { return this.forwardSpeed; }
    /** Smoothed vertical speed, blocks per tick. */
    public float climbSpeed() { return this.climbSpeed; }
    /** Smoothed change of forward speed, blocks per tick per tick. */
    public float acceleration() { return this.acceleration; }
    /** The raw yaw change it was given, degrees. */
    public float lastYawDelta() { return this.lastYawDelta; }
    public float lastMaxRoll() { return this.lastMaxRoll; }
    public boolean lastAirborne() { return this.lastAirborne; }
    public float lastPitchAuthority() { return this.lastPitchAuthority; }
    public float lastMaxPitch() { return this.lastMaxPitch; }
    public float lastExtraPitch() { return this.lastExtraPitch; }
    /** 0 to 1: how much of the climb angle counted, from the forward speed. */
    public float lastPathWeight() { return this.lastPathWeight; }
    /** What the pitch spring was pulling toward, degrees. */
    public float lastTargetPitch() { return this.lastTargetPitch; }
    /** What the roll spring was pulling toward, degrees. */
    public float lastTargetRoll() { return this.lastTargetRoll; }

    private static float lerp(float t, float from, float to) {
        return from + t * (to - from);
    }

    private static float smoothstep(float t) {
        float x = clamp(t, 0.0F, 1.0F);
        return x * x * (3.0F - 2.0F * x);
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
