package net.darkblade.deluxelib.entity;

import net.darkblade.deluxelib.entity.ai.navigation.SmartFlyingNavigation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.control.FlyingMoveControl;
import net.minecraft.world.entity.ai.control.MoveControl;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.EnumSet;

/**
 * Reusable base for creatures that both walk on the ground and fly.
 *
 * <h3>Dual Navigation</h3>
 * Maintains a {@code groundNavigation} and a {@code flyingNavigation} instance.
 * {@link #switchToGroundNav()} / {@link #switchToFlyNav()} swap them at safe moments
 * (start of takeoff, completion of landing).
 *
 * <h3>Flight Lifecycle</h3>
 * <pre>
 *   GROUNDED ──(groundRestTimer reaches 0)──► TakeoffGoal.start()
 *     └─ beginTakeoff() → IS_TAKING_OFF=true, IS_FLYING=true, flyNav, noGravity
 *     └─ onTakeoffBegin() hook → play animation
 *     └─ TakeoffGoal.tick() calls shouldCompleteTakeoff() each tick
 *     └─ completeTakeoff() → IS_TAKING_OFF=false, onTakeoffComplete() hook
 *   SOARING ──(flightDurationTimer ≥ maxFlightTicks)──► beginLanding()
 *     └─ IS_LANDING=true, noGravity=false, nav stopped
 *     └─ onLandingBegin() hook → play animation
 *     └─ LandingGoal.tick() controls descent, checks shouldCompleteLanding()
 *     └─ completeLanding() → IS_LANDING=false, IS_FLYING=false, groundNav, reset timer
 * </pre>
 *
 * <h3>Animation Hooks (override in subclass)</h3>
 * {@link #onTakeoffBegin()}, {@link #onTakeoffComplete()},
 * {@link #onLandingBegin()}, {@link #onLandingComplete()}
 *
 * <h3>Goal Registration</h3>
 * Call {@link #registerFlightGoals(int, int, int)} from your {@code registerGoals()} with
 * the desired priorities for takeoff, wander, and landing goals.
 * Add {@code WaterAvoidingRandomStrollGoal} at a lower priority for ground walking —
 * it won't conflict because the flight wander goal only holds the MOVE flag while airborne.
 *
 * <h3>Visual Pitch/Roll</h3>
 * {@link #flightPitch} and {@link #flightRoll} are calculated server-side each tick and are
 * publicly readable by the model's {@code setupAnim}. Apply them to the body/root bone for
 * realistic banking and nose-up/nose-down during flight.
 */
public abstract class AbstractFlyingEntity extends Monster {

    // -----------------------------------------------------------------------
    // Synced state — shared across all subclasses
    // -----------------------------------------------------------------------
    private static final EntityDataAccessor<Boolean> DATA_IS_FLYING =
            SynchedEntityData.defineId(AbstractFlyingEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> DATA_IS_TAKING_OFF =
            SynchedEntityData.defineId(AbstractFlyingEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> DATA_IS_LANDING =
            SynchedEntityData.defineId(AbstractFlyingEntity.class, EntityDataSerializers.BOOLEAN);
    /**
     * Synced so that the client's MobAnimator auto-start loop evaluates {@link #isFlyingMoving()}
     * with the same value as the server. Without this, the client would re-start fly_sprint
     * every tick the server stops it, causing an endless oscillation between the two animations.
     */
    private static final EntityDataAccessor<Boolean> DATA_IS_FLYING_MOVING =
            SynchedEntityData.defineId(AbstractFlyingEntity.class, EntityDataSerializers.BOOLEAN);

    // -----------------------------------------------------------------------
    // Navigation
    // -----------------------------------------------------------------------
    protected PathNavigation groundNavigation;
    protected PathNavigation flyingNavigation;
    private boolean usingGroundNav = true;

    // -----------------------------------------------------------------------
    // Visual rotation — read by the model each frame
    // -----------------------------------------------------------------------
    public float flightPitch;
    public float prevFlightPitch;
    public float flightRoll;
    public float prevFlightRoll;
    private float smoothedVerticalSpeed;

    // -----------------------------------------------------------------------
    // Animation hysteresis — server-side only (play conditions are server-authoritative)
    // -----------------------------------------------------------------------
    /**
     * Smoothed squared horizontal speed with asymmetric lerp.
     * Rises slowly (0.15 factor), falls quickly (0.5 factor) to prevent animation flicker.
     */
    protected double smoothedHorizontalSpeed;
    /** Ticks remaining before flyingMoving can flip back to false (hold timer). */
    protected int flyAnimHoldTicks;
    /**
     * Local server-side computed value — mirrored into {@link #DATA_IS_FLYING_MOVING} each tick
     * so the client's auto-start loop and the server's condition checks always agree.
     */
    private boolean flyingMovingLocal;
    /**
     * True while the entity is descending toward the ground before the landing transition.
     * Exposed so {@link #tickFlyingMoving()} can lock the animation to idle_fly for a smooth
     * glide-in instead of erratically flickering between fly_sprint and idle_fly.
     */
    protected boolean seekingGround;

    // -----------------------------------------------------------------------
    // Timers
    // -----------------------------------------------------------------------
    /** Counts down to 0 while grounded; takeoff triggers when it hits 0. */
    protected int groundRestTimer = 100;
    /** Counts up while actively flying (not taking off or landing). */
    protected int flightDurationTimer;
    /** Set at the start of each flight period; landing triggers when exceeded. */
    private int maxFlightTicks;

    // -----------------------------------------------------------------------
    // Constructor
    // -----------------------------------------------------------------------
    protected AbstractFlyingEntity(EntityType<? extends AbstractFlyingEntity> type, Level level) {
        super(type, level);
        // Navigation is built in createNavigation(); moveControl stays default until first flight.
    }

    // -----------------------------------------------------------------------
    // Fall damage — flying creatures never take fall damage
    // -----------------------------------------------------------------------
    @Override
    public boolean causeFallDamage(float fallDistance, float multiplier,
                                   net.minecraft.world.damagesource.DamageSource source) {
        return false;
    }

    // -----------------------------------------------------------------------
    // Navigation factory
    // -----------------------------------------------------------------------
    @Override
    protected @NotNull PathNavigation createNavigation(@NotNull Level level) {
        this.groundNavigation = createGroundNavigation(level);
        this.flyingNavigation = createFlightNavigation(level);
        return this.groundNavigation;
    }

    protected PathNavigation createGroundNavigation(Level level) {
        return new GroundPathNavigation(this, level);
    }

    protected PathNavigation createFlightNavigation(Level level) {
        SmartFlyingNavigation nav = new SmartFlyingNavigation(this, level);
        nav.setCanOpenDoors(false);
        nav.setCanFloat(true);
        nav.setCanPassDoors(true);
        return nav;
    }

    protected MoveControl createGroundMoveControl() {
        return new MoveControl(this);
    }

    protected MoveControl createFlyMoveControl() {
        return new FlyingMoveControl(this, 10, true);
    }

    protected void switchToGroundNav() {
        if (!usingGroundNav) {
            this.moveControl = createGroundMoveControl();
            this.navigation = this.groundNavigation;
            this.usingGroundNav = true;
        }
    }

    protected void switchToFlyNav() {
        if (usingGroundNav) {
            this.moveControl = createFlyMoveControl();
            this.navigation = this.flyingNavigation;
            this.usingGroundNav = false;
        }
    }

    // -----------------------------------------------------------------------
    // Synced state accessors
    // -----------------------------------------------------------------------
    public boolean isFlying() { return this.entityData.get(DATA_IS_FLYING); }
    public boolean isTakingOff() { return this.entityData.get(DATA_IS_TAKING_OFF); }
    public boolean isLanding() { return this.entityData.get(DATA_IS_LANDING); }

    protected void setFlying(boolean v) { this.entityData.set(DATA_IS_FLYING, v); }
    protected void setTakingOff(boolean v) { this.entityData.set(DATA_IS_TAKING_OFF, v); }
    protected void setLanding(boolean v) { this.entityData.set(DATA_IS_LANDING, v); }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(DATA_IS_FLYING, false);
        this.entityData.define(DATA_IS_TAKING_OFF, false);
        this.entityData.define(DATA_IS_LANDING, false);
        this.entityData.define(DATA_IS_FLYING_MOVING, false);
    }

    // -----------------------------------------------------------------------
    // Flight lifecycle
    // -----------------------------------------------------------------------
    protected void beginTakeoff() {
        switchToFlyNav();
        setFlying(true);
        setTakingOff(true);
        this.setNoGravity(true);
        this.flightDurationTimer = 0;
        this.maxFlightTicks = computeMaxFlightTicks();
        this.resetFallDistance();
        // Initial upward kick — TakeoffGoal.tick() sustains the lift throughout the animation
        this.setDeltaMovement(0, getTakeoffLiftSpeed() * 3.0, 0);
        onTakeoffBegin();
    }

    protected void completeTakeoff() {
        setTakingOff(false);
        onTakeoffComplete();
    }

    protected void beginLanding() {
        setLanding(true);
        // Switch to ground move control now so FlyingMoveControl (hoversInPlace) can no longer
        // scale() or counteract the manual descent velocity set each tick by LandingGoal.
        switchToGroundNav();
        this.navigation.stop();
        this.resetFallDistance(); // prevents accumulated flight fall distance from causing damage
        // noGravity stays true — LandingGoal controls descent velocity.
        // Gravity is restored in completeLanding() once the entity is on the ground.
        onLandingBegin();
    }

    protected void completeLanding() {
        setLanding(false);
        setFlying(false);
        this.setNoGravity(false);
        this.resetFallDistance();
        this.setDeltaMovement(Vec3.ZERO); // stop any residual downward motion
        switchToGroundNav();
        this.groundRestTimer = computeGroundRestTicks();
        this.smoothedHorizontalSpeed = 0;
        this.flyingMovingLocal = false;
        this.flyAnimHoldTicks = 0;
        this.seekingGround = false;
        this.entityData.set(DATA_IS_FLYING_MOVING, false);
        onLandingComplete();
    }

    // -----------------------------------------------------------------------
    // Animation hooks — override in subclass to play animations
    // -----------------------------------------------------------------------
    protected void onTakeoffBegin() {}
    protected void onTakeoffComplete() {}
    protected void onLandingBegin() {}
    protected void onLandingComplete() {}

    // -----------------------------------------------------------------------
    // Configuration — override to tune the creature's flight behaviour
    // -----------------------------------------------------------------------
    /** Minimum altitude in blocks above the terrain beneath the entity. */
    protected double getMinFlightAltitude() { return 8.0; }
    /** Maximum Y coordinate the creature will ever target during flight. */
    protected double getMaxFlightY() { return 80.0; }
    /** Horizontal wander radius in blocks. */
    protected double getWanderHorizontalRadius() { return 20.0; }
    /** Ticks the creature rests on the ground before attempting takeoff. */
    protected int computeGroundRestTicks() { return 80 + this.random.nextInt(80); }
    /** Maximum ticks in the air before initiating landing. */
    protected int computeMaxFlightTicks() { return 200 + this.random.nextInt(200); }
    /** Descent speed in blocks/tick applied during the landing approach. */
    protected double getLandingDescentSpeed() { return 0.08; }
    /** Upward speed in blocks/tick applied each tick of TakeoffGoal so the entity visibly lifts off. */
    protected double getTakeoffLiftSpeed() { return 0.10; }
    /**
     * Altitude above terrain (in blocks) at which the entity stops seeking ground and
     * triggers the actual landing animation/transition.
     */
    protected double getLandingApproachAltitude() { return 4.0; }

    /**
     * True when the creature has been moving fast enough in the air long enough to warrant
     * a sprint/flap animation. Incorporates hysteresis so the transition is smooth.
     * Reads a synced EDA so that the client's MobAnimator auto-start loop evaluates the same
     * value as the server, preventing the client from re-starting fly_sprint after the server
     * has stopped it (which would otherwise cause an animation oscillation loop).
     */
    public boolean isFlyingMoving() { return this.entityData.get(DATA_IS_FLYING_MOVING); }

    /**
     * True while the entity is descending toward the ground prior to the landing transition.
     * During this phase the animation is locked to idle_fly (glide-in), so checking this
     * in play conditions is usually unnecessary — but it is available for subclasses that
     * want specialised visuals during the descent approach.
     */
    public boolean isSeekingGround() { return this.seekingGround; }

    // -----------------------------------------------------------------------
    // Wander target — altitude-biased, ground-clearance clamped
    // -----------------------------------------------------------------------
    @Nullable
    protected Vec3 findFlightWanderTarget() {
        for (int attempt = 0; attempt < 30; attempt++) {
            // Direction: biased toward current facing but with full 360° variation
            double radius = getWanderHorizontalRadius() * (0.5 + this.random.nextDouble() * 0.5);
            float yawRad = (float) Math.toRadians(this.getYRot());
            double fwdX = -Math.sin(yawRad);
            double fwdZ = Math.cos(yawRad);
            double sideAngle = (this.random.nextDouble() - 0.5) * Math.PI * 2.0;
            double cos = Math.cos(sideAngle);
            double sin = Math.sin(sideAngle);
            double dirX = fwdX * cos - fwdZ * sin;
            double dirZ = fwdX * sin + fwdZ * cos;

            double x = this.getX() + dirX * radius;
            double z = this.getZ() + dirZ * radius;

            // Altitude bias: 30% climb, 30% descend, 40% maintain
            double r = this.random.nextDouble();
            double y;
            if (r < 0.3) {
                y = this.getY() + 5.0 + this.random.nextDouble() * 15.0;
            } else if (r < 0.6) {
                y = this.getY() - 5.0 - this.random.nextDouble() * 10.0;
            } else {
                y = this.getY() + (this.random.nextDouble() - 0.5) * 10.0;
            }

            // Ground clearance: stay above terrain
            double groundY = findGroundY(x, z);
            y = Math.max(y, groundY + getMinFlightAltitude());
            y = Math.min(y, getMaxFlightY());

            BlockPos target = BlockPos.containing(x, y, z);
            if (this.level().hasChunkAt(target) && this.level().getBlockState(target).isAir()) {
                return new Vec3(x, y, z);
            }
        }
        return null;
    }

    /** Finds the Y coordinate of the first solid block below (x, z) from the entity's current Y. */
    private double findGroundY(double x, double z) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos((int) x, (int) this.getY(), (int) z);
        int minY = this.level().getMinBuildHeight();
        while (pos.getY() > minY && this.level().getBlockState(pos).isAir()) {
            pos.move(Direction.DOWN);
        }
        return pos.getY() + 1.0;
    }

    // -----------------------------------------------------------------------
    // Visual pitch/roll — calculated server-side, read by model
    // -----------------------------------------------------------------------
    private void tickRotation() {
        this.prevFlightPitch = this.flightPitch;
        this.prevFlightRoll = this.flightRoll;

        if (!isFlying() && !isTakingOff()) {
            this.flightPitch = Mth.lerp(0.1f, this.flightPitch, 0f);
            this.flightRoll = Mth.lerp(0.1f, this.flightRoll, 0f);
            this.smoothedVerticalSpeed = 0f;
            return;
        }

        float vertY = (float) this.getDeltaMovement().y;
        if (Math.abs(vertY) < 0.01f) vertY = 0f;
        this.smoothedVerticalSpeed = Mth.lerp(0.08f, this.smoothedVerticalSpeed, vertY);

        // Pitch: nose-up during ascent, nose-down during descent
        float targetPitch = Mth.clamp(this.smoothedVerticalSpeed * 100f, -40f, 40f);
        this.flightPitch = Mth.lerp(0.06f, this.flightPitch, targetPitch);

        // Roll: bank into turns, scaled by current speed
        float yawDelta = Mth.wrapDegrees(this.getYRot() - this.yRotO);
        if (Math.abs(yawDelta) < 0.3f) yawDelta = 0f;
        float speedFactor = (float) Math.min(1.0, this.getDeltaMovement().horizontalDistance() * 3.0);
        float targetRoll = Mth.clamp(-yawDelta * 4f * speedFactor, -45f, 45f);
        this.flightRoll = Mth.lerp(0.06f, this.flightRoll, targetRoll);
    }

    // -----------------------------------------------------------------------
    // aiStep
    // -----------------------------------------------------------------------
    @Override
    public void aiStep() {
        super.aiStep();
        tickRotation();
        tickFlyingMoving();

        if (isFlying() && !isTakingOff() && !isLanding()) {
            this.flightDurationTimer++;
        }
        if (!isFlying() && !isTakingOff() && !isLanding() && this.groundRestTimer > 0) {
            this.groundRestTimer--;
        }
    }

    private void tickFlyingMoving() {
        // Client reads isFlyingMoving() from the synced EDA — running the hysteresis logic here
        // would overwrite the server's EDA value with a locally-computed one (client never has
        // seekingGround set, so its local result is always wrong during the landing descent).
        if (this.level().isClientSide) return;

        boolean next;
        // During seekingGround the entity descends with near-zero horizontal speed, which would
        // cause the hysteresis to flicker between fly_sprint and idle_fly. Lock to idle_fly
        // so the descent reads as a controlled glide rather than an erratic animation battle.
        if (!isFlying() || isTakingOff() || isLanding() || this.seekingGround) {
            this.smoothedHorizontalSpeed = 0;
            this.flyAnimHoldTicks = 0;
            next = false;
        } else {
            double sq = this.getDeltaMovement().horizontalDistanceSqr();
            // Asymmetric smoothing: slow to rise (momentum feels real), fast to fall (responsive stop)
            this.smoothedHorizontalSpeed = sq > this.smoothedHorizontalSpeed
                    ? this.smoothedHorizontalSpeed * 0.85 + sq * 0.15
                    : this.smoothedHorizontalSpeed * 0.5 + sq * 0.5;
            if (this.flyAnimHoldTicks > 0) this.flyAnimHoldTicks--;

            if (!this.flyingMovingLocal && this.smoothedHorizontalSpeed > 0.002) {
                this.flyingMovingLocal = true;
                this.flyAnimHoldTicks = 50; // ~2.5 s hold before going back to idle_fly
            } else if (this.flyingMovingLocal && this.smoothedHorizontalSpeed < 0.0003 && this.flyAnimHoldTicks <= 0) {
                this.flyingMovingLocal = false;
            }
            next = this.flyingMovingLocal;
        }
        // Mirror to EDA only on change — EDA.set is a no-op when the value is unchanged,
        // so this is effectively free on steady-state ticks.
        if (next != this.entityData.get(DATA_IS_FLYING_MOVING)) {
            this.entityData.set(DATA_IS_FLYING_MOVING, next);
        }
    }

    // -----------------------------------------------------------------------
    // Goal registration helper
    // -----------------------------------------------------------------------

    /**
     * Registers the three flight goals at the given priorities.
     * Call from your {@code registerGoals()} implementation.
     *
     * <pre>
     *   registerFlightGoals(1, 2, 3);
     *   goalSelector.addGoal(4, new WaterAvoidingRandomStrollGoal(this, 0.8));
     * </pre>
     */
    protected void registerFlightGoals(int takeoffPriority, int wanderPriority, int landPriority) {
        this.goalSelector.addGoal(takeoffPriority, new TakeoffGoal());
        this.goalSelector.addGoal(wanderPriority, new FlightWanderGoal());
        this.goalSelector.addGoal(landPriority, new LandingGoal());
    }

    // -----------------------------------------------------------------------
    // TakeoffGoal
    // -----------------------------------------------------------------------
    protected class TakeoffGoal extends Goal {

        public TakeoffGoal() {
            // No MOVE flag — does not block ground walking goals
        }

        @Override
        public boolean canUse() {
            return !isFlying() && !isTakingOff() && !isLanding() && groundRestTimer <= 0;
        }

        @Override
        public boolean canContinueToUse() {
            return isTakingOff();
        }

        @Override
        public void start() {
            beginTakeoff();
        }

        @Override
        public void tick() {
            // Sustain upward lift so the entity visibly rises off the ground.
            // noGravity=true so this velocity isn't fought by gravity; we just override each tick
            // to counteract any braking from the move control.
            Vec3 m = getDeltaMovement();
            if (m.y < getTakeoffLiftSpeed()) {
                setDeltaMovement(m.x * 0.6, getTakeoffLiftSpeed(), m.z * 0.6);
            }

            if (shouldCompleteTakeoff()) {
                completeTakeoff();
            }
        }

        /**
         * Override to delay completion until the takeoff animation finishes.
         * Default: complete immediately (1 tick after start).
         */
        protected boolean shouldCompleteTakeoff() {
            return true;
        }
    }

    // -----------------------------------------------------------------------
    // FlightWanderGoal
    // -----------------------------------------------------------------------
    protected class FlightWanderGoal extends Goal {

        public FlightWanderGoal() {
            this.setFlags(EnumSet.of(Flag.MOVE));
        }

        @Override
        public boolean canUse() {
            return isFlying() && !isTakingOff() && !isLanding();
        }

        @Override
        public boolean canContinueToUse() {
            return isFlying() && !isLanding();
        }

        @Override
        public void start() {
            seekingGround = false;
        }

        @Override
        public void tick() {
            if (isTakingOff()) return;

            if (seekingGround) {
                tickSeekGround();
                return;
            }

            // Time to land? Start descending toward ground first.
            if (flightDurationTimer >= maxFlightTicks) {
                seekingGround = true;
                getNavigation().stop();
                return;
            }

            // Normal flight wander
            if (getNavigation().isDone()) {
                Vec3 target = findFlightWanderTarget();
                if (target != null) {
                    getNavigation().moveTo(target.x, target.y, target.z, 1.0);
                }
            }
        }

        /**
         * Descends toward the ground. Once within {@link #getLandingApproachAltitude()} blocks
         * of terrain, calls {@link #beginLanding()} and hands off to LandingGoal.
         *
         * <p>Velocity is applied directly instead of via FlyingPathNavigation because a nav
         * target at the same X/Z but lower Y forces FlyingMoveControl to call
         * {@code atan2(0, 0)}, producing an arbitrary yaw and causing the entity to spin on
         * its axis while descending. Directly setting deltaMovement keeps the entity's facing
         * direction intact and produces a clean idle-fly glide-in.
         */
        private void tickSeekGround() {
            double groundY = findGroundY(getX(), getZ());
            double distToGround = getY() - groundY;

            if (distToGround <= getLandingApproachAltitude()) {
                seekingGround = false;
                beginLanding();
                return;
            }

            // Descend at 2× landing speed so the approach doesn't drag on.
            // Damp horizontal drift so the entity drops mostly in place while keeping
            // whatever heading it had when it decided to land.
            Vec3 m = getDeltaMovement();
            setDeltaMovement(m.x * 0.7, -getLandingDescentSpeed() * 2.0, m.z * 0.7);
        }
    }

    // -----------------------------------------------------------------------
    // LandingGoal
    // -----------------------------------------------------------------------
    protected class LandingGoal extends Goal {

        public LandingGoal() {
            this.setFlags(EnumSet.of(Flag.MOVE));
        }

        @Override
        public boolean canUse() {
            return isLanding();
        }

        @Override
        public boolean canContinueToUse() {
            return isLanding();
        }

        @Override
        public void tick() {
            // Controlled descent: noGravity is still true, we manually push entity down.
            // Horizontal motion is damped so the entity drops mostly vertically.
            Vec3 motion = getDeltaMovement();
            double descentSpeed = computeDescentSpeed();
            setDeltaMovement(motion.x * 0.8, descentSpeed, motion.z * 0.8);

            if (shouldCompleteLanding()) {
                completeLanding();
            }
        }

        private double computeDescentSpeed() {
            // Constant descent: the entity arrives near the ground before LandingGoal starts
            // (seekingGround handles the altitude approach), so we just need a steady sink rate.
            return -getLandingDescentSpeed();
        }

        /**
         * Override to delay completion until a landing animation finishes.
         * Default: completes when the entity physically touches the ground.
         */
        protected boolean shouldCompleteLanding() {
            return onGround() || verticalCollision;
        }
    }
}
