package net.darkblade.deluxelib.entity;

import net.darkblade.deluxelib.entity.ai.navigation.SmartFlyingNavigation;
import net.darkblade.deluxelib.entity.ai.pathing.SmoothFlyingMoveControl;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.Direction;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.control.FlyingMoveControl;
import net.minecraft.world.entity.ai.control.MoveControl;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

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
 * {@link #flightPitch} and {@link #flightRoll} are recalculated each tick on both sides. The
 * client derives them from the interpolated position deltas through {@link FlightTilt} —
 * deltaMovement is NOT synced for mobs, so a client that read the server formula's inputs would
 * always see ~0 and render the flight rigidly level. The server keeps a rough approximation for
 * code that reads them there. Apply them in the renderer via
 * {@code net.darkblade.deluxelib.client.render.FlyingMobRenderer} (or your own setupRotations).
 * Tune with {@link #getFlightPitchAuthority()} (0 while a clip owns the body's pitch),
 * {@link #getFlightMaxPitch()}, {@link #getFlightMaxRoll()} and {@link #isFlightTiltActive()}; models can add secondary
 * motion from {@link #flightTilt()}.
 */
public abstract class AbstractFlyingEntity extends PathfinderMob {

    /** Used by the lifecycle idempotency guards to surface duplicate begin/complete calls. */
    private static final Logger LOGGER = LogUtils.getLogger();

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
    /**
     * Synced walking flag with hysteresis for ground idle/walk play conditions. deltaMovement
     * is not synced for mobs (a client-side speed check is unreliable), and a raw server-side
     * check flickers on brief pathfinding pauses, restarting the idle/walk crossfade every few
     * ticks — this flag holds the walking state for a few ticks before dropping it.
     */
    private static final EntityDataAccessor<Boolean> DATA_IS_GROUND_MOVING =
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
    /**
     * Nose-up pitch and bank of the whole body, degrees. On the client they mirror
     * {@link #flightTilt()} every tick (prev = the tilt at partial tick 0), so reading them, or
     * zeroing them after {@code super.aiStep()} to drive your own lean, still works as before.
     */
    public float flightPitch;
    public float prevFlightPitch;
    public float flightRoll;
    public float prevFlightRoll;
    private float smoothedVerticalSpeed;
    /** Client only: the spring-driven lean behind flightPitch/flightRoll. */
    private final FlightTilt flightTilt = new FlightTilt();
    /** Client only: the yaw at the tilt's previous tick; NaN until the first one. */
    private float tiltLastYaw = Float.NaN;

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
    /** True while paused mid-air between wander legs. Set by FlightWanderGoal; lets
     * {@link #tickFlyingMoving()} drop the sprint-hold timer immediately so the hover
     * animation (idle_fly) appears as soon as the entity stops instead of ~2.5s later. */
    private boolean flightHovering;
    /** Ticks remaining before {@link #isGroundMoving()} may flip back to false. */
    private final MovementHysteresis groundMovement = new MovementHysteresis();

    /** Desplazamiento horizontal al cuadrado por encima del cual se considera que anda. */
    private static final double GROUND_MOVE_EPSILON_SQR = 1.0E-4;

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

    /** Not a vanilla Monster subclass: without this, Mob#shouldDropExperience defaults to false
     *  and these mobs would drop no XP. Override to change per-mob. */
    @Override
    public boolean shouldDropExperience() {
        return true;
    }

    /** Corpse lingers until the death variant registered via {@code MobAnimator#registerDeath}
     * finishes (vanilla removes at 20 ticks). AbstractFlyingEntity itself doesn't require
     * Animatable, so non-animated subclasses fall through to vanilla behavior. */
    @Override
    protected void tickDeath() {
        if (this instanceof net.darkblade.deluxelib.anim.Animatable<?> animatable) {
            animatable.animator().tickDeath();
        } else {
            super.tickDeath();
        }
    }

    /** A mob dying mid-flight still has noGravity set — without clearing it the corpse floats in
     * place instead of falling, and a falling-death chain ({@code MobAnimator#registerFallingDeath})
     * never reaches its impact stage. Dead mobs are immobile (no move control ticks), but physics
     * still applies, so clearing the flag is all it takes for the body to drop. */
    @Override
    public void die(@NotNull net.minecraft.world.damagesource.DamageSource damageSource) {
        super.die(damageSource);
        if (!this.level().isClientSide && this.isFlying()) {
            this.setNoGravity(false);
            this.getNavigation().stop();
        }
    }

    // -----------------------------------------------------------------------
    // Persistence — the flight EDAs aren't saved to NBT, so without this a chunk
    // reload drops a mid-flight entity back into grounded logic while it floats
    // in the air (ground idle animation, no flight goals) until the rest timer
    // happens to force a takeoff.
    // -----------------------------------------------------------------------
    @Override
    public void addAdditionalSaveData(@NotNull CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putBoolean("DlxFlying", isFlying());
        tag.putInt("DlxFlightDuration", this.flightDurationTimer);
        tag.putInt("DlxMaxFlightTicks", this.maxFlightTicks);
        tag.putInt("DlxGroundRest", this.groundRestTimer);
    }

    @Override
    public void readAdditionalSaveData(@NotNull CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("DlxGroundRest")) {
            this.groundRestTimer = tag.getInt("DlxGroundRest");
        }
        if (tag.getBoolean("DlxFlying")) {
            // Resume as plain cruising flight. Takeoff/landing phases are deliberately not
            // restored: if the save happened mid-landing, the restored duration timer is
            // already past its limit, so the entity simply descends and lands again cleanly.
            startAirborne();
            this.flightDurationTimer = tag.getInt("DlxFlightDuration");
            this.maxFlightTicks = Math.max(1, tag.getInt("DlxMaxFlightTicks"));
        }
    }

    /**
     * Puts the entity straight into cruising flight, skipping the takeoff phase. For entities
     * spawned mid-air (event spawns, summons) that must not start in grounded logic — without
     * this they float in the air playing the ground idle until the rest timer forces a takeoff.
     * Call right after adding the entity to the level.
     */
    public void startAirborne() {
        switchToFlyNav();
        setFlying(true);
        this.setNoGravity(true);
        this.flightDurationTimer = 0;
        this.maxFlightTicks = computeMaxFlightTicks();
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
        return new SmoothFlyingMoveControl(this, 10, true, getFlightYawTurnSpeed());
    }

    /** Max body-yaw turn per tick (degrees) while flying toward a target. Vanilla's 90°/tick
     * snaps the whole body around in 1-2 ticks on every retarget; ~8°/tick carves smooth arcs
     * that the banking roll reads as a natural lean. */
    protected float getFlightYawTurnSpeed() { return 8.0f; }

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
        this.entityData.define(DATA_IS_GROUND_MOVING, false);
    }

    /**
     * True while walking on the ground, with hysteresis (see {@link #DATA_IS_GROUND_MOVING}).
     * Use in idle/walk play conditions instead of checking deltaMovement directly.
     */
    public boolean isGroundMoving() { return this.entityData.get(DATA_IS_GROUND_MOVING); }

    // -----------------------------------------------------------------------
    // Flight lifecycle
    // -----------------------------------------------------------------------
    protected void beginTakeoff() {
        if (isFlying()) {
            LOGGER.warn("[DeluxeLib] beginTakeoff while already flying — duplicate suppressed (id {})", getId());
            return;
        }
        switchToFlyNav();
        setFlying(true);
        setTakingOff(true);
        this.setNoGravity(true);
        this.flightDurationTimer = 0;
        this.maxFlightTicks = computeMaxFlightTicks();
        this.resetFallDistance();
        this.setDeltaMovement(0, getTakeoffLiftSpeed() * 3.0, 0);
        onTakeoffBegin();
    }

    protected void completeTakeoff() {
        setTakingOff(false);
        onTakeoffComplete();
    }

    protected void beginLanding() {
        if (isLanding()) {
            LOGGER.warn("[DeluxeLib] beginLanding while already landing — duplicate suppressed (id {})", getId());
            return;
        }
        setLanding(true);
        switchToGroundNav();
        this.navigation.stop();
        this.resetFallDistance();
        onLandingBegin();
    }

    protected void completeLanding() {
        if (!isLanding()) {
            LOGGER.warn("[DeluxeLib] completeLanding while not landing — duplicate suppressed (id {})", getId());
            return;
        }
        setLanding(false);
        setFlying(false);
        this.setNoGravity(false);
        this.resetFallDistance();
        this.setDeltaMovement(Vec3.ZERO);
        switchToGroundNav();
        this.groundRestTimer = computeGroundRestTicks();
        this.smoothedHorizontalSpeed = 0;
        this.flyingMovingLocal = false;
        this.flyAnimHoldTicks = 0;
        this.seekingGround = false;
        this.flightHovering = false;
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
    /** Maximum altitude in blocks above the terrain the creature will target during flight.
     * Relative to the ground, NOT an absolute world Y — an absolute cap silently pushes every
     * wander target underground on tall terrain, pinning the mob against the floor. */
    protected double getMaxFlightAltitude() { return 30.0; }
    /** Horizontal wander radius in blocks. */
    protected double getWanderHorizontalRadius() { return 20.0; }
    /** Ticks the creature rests on the ground before attempting takeoff. */
    protected int computeGroundRestTicks() { return 80 + this.random.nextInt(80); }

    /**
     * Veto on taking off at all, checked every time the take-off goal asks to run.
     *
     * <p>Distinct from {@code computeGroundRestTicks}, which only says how long to wait: this says
     * "not yet, regardless of the timer". The case it exists for is a creature that should sit at
     * its nest until something happens — a player coming close, or a target appearing.
     *
     * <p>Missed by the 1.20.1 port until the arpy, the first consumer to override it, failed to
     * compile against a base class that no longer declared it.
     */
    protected boolean shouldStayGrounded() { return false; }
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
    /** Forward speed in blocks/tick during the powered descent toward the landing approach. */
    protected double getDescentForwardSpeed() { return 0.25; }
    /** Extra nose-up pitch (degrees) blended in while landing — the flare that sells the touchdown.
     * Scaled by {@link #getFlightPitchAuthority()}, so a landing clip that owns the pitch gets none. */
    protected float getFlarePitchUp() { return 12.0f; }
    /**
     * Whether the physics flight tilt (flightPitch/flightRoll) keeps applying during the takeoff
     * phase. Return false when an authored take_off animation owns the pose — the near-vertical
     * climb otherwise reads as full nose-up layered on top of the keyframes. The tilt then eases
     * to 0 while taking off and fades back in smoothly once the takeoff completes, so a renderer
     * using FlyingMobRenderer needs no special handling. To drop only the pitch and keep the
     * roll, return 0 from {@link #getFlightPitchAuthority()} while taking off instead.
     */
    protected boolean applyTiltDuringTakeoff() { return true; }
    /**
     * Hard cap on landing duration in ticks. Past it the landing force-completes and gravity
     * finishes the touchdown (flying entities take no fall damage), so a strict completion
     * override or step-up bouncing against a slope can never leave the entity stuck landing.
     */
    protected int getMaxLandingTicks() { return 100; }
    /** Ticks to hover in place (idle_fly) between wander legs. */
    protected int computeFlightHoverTicks() { return 30 + this.random.nextInt(50); }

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

    /** Ticks of flight allowed for the current airborne stint, against {@code flightDurationTimer}. */
    public int getMaxFlightTicks() { return this.maxFlightTicks; }

    /** True during the deliberate mid-air pause between two wander legs. */
    public boolean isFlightHovering() { return this.flightHovering; }

    /** True while the ground navigation and move control are the active pair. */
    public boolean isUsingGroundNav() { return this.usingGroundNav; }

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

            // Ground clearance: stay above terrain. Uses the heightmap, NOT findGroundY — the
            // downward scan starts at the entity's own Y, so on a target column taller than the
            // entity (hillside) it starts inside solid rock and reports "ground" at the entity's
            // altitude, ratcheting every wander leg +minAltitude higher until the flight ceiling.
            double groundY = this.level().getHeight(Heightmap.Types.MOTION_BLOCKING, (int) x, (int) z);
            y = Math.max(y, groundY + getMinFlightAltitude());
            y = Math.min(y, groundY + getMaxFlightAltitude());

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
        // If the start block is non-air (feet clipping foliage while gliding through a canopy),
        // the downward scan would report "ground" right at the entity's feet and trigger a
        // spurious instant landing in mid-air. Step up to the first air gap so the top of
        // whatever we're inside counts as the ground (birds perch on canopies).
        int maxY = this.level().getMaxBuildHeight();
        while (pos.getY() < maxY && !this.level().getBlockState(pos).isAir()) {
            pos.move(Direction.UP);
        }
        int minY = this.level().getMinBuildHeight();
        while (pos.getY() > minY && this.level().getBlockState(pos).isAir()) {
            pos.move(Direction.DOWN);
        }
        return pos.getY() + 1.0;
    }

    // -----------------------------------------------------------------------
    // Direct flight steering — phantom-style velocity blending
    // -----------------------------------------------------------------------
    /**
     * Blends the current velocity toward {@code target} each tick and turns the body with the
     * capped {@link #getFlightYawTurnSpeed()} rate. Produces smooth arcs with none of the
     * stair-step bouncing that flying path navigation causes — stop the navigation first and
     * call this every tick from a goal (circling, approaches, escapes). On a horizontal
     * collision the velocity deflects upward so the entity climbs over the obstacle.
     *
     * @param accel blend factor per tick toward the desired velocity (0.1–0.15 feels heavy
     *              and gliding, 0.3+ darts). {@code 0.12} matches a phantom-like cruise.
     */
    protected void steerTowards(Vec3 target, double speed, double accel) {
        Vec3 to = target.subtract(this.position());
        double dist = to.length();
        if (dist < 0.3) {
            return;
        }
        Vec3 current = this.getDeltaMovement();
        Vec3 desired = to.scale(speed / dist);
        Vec3 vel = current.add(desired.subtract(current).scale(accel));
        if (this.horizontalCollision) {
            vel = new Vec3(vel.x * 0.5, Math.max(vel.y, 0.2), vel.z * 0.5);
        }
        this.setDeltaMovement(vel);
        if (vel.horizontalDistanceSqr() > 1.0E-4) {
            faceHeading(vel.x, vel.z, getFlightYawTurnSpeed());
        }
    }

    /** Turns body yaw toward the horizontal heading (dx, dz), at most {@code maxTurnDegrees}
     * per call. The capped turn rate is what feeds a readable banking roll in tickRotation. */
    protected void faceHeading(double dx, double dz, float maxTurnDegrees) {
        if (dx * dx + dz * dz < 1.0E-4) {
            return;
        }
        float wantYaw = (float) (Mth.atan2(dz, dx) * (180.0 / Math.PI)) - 90.0F;
        float newYaw = Mth.approachDegrees(this.getYRot(), wantYaw, maxTurnDegrees);
        this.setYRot(newYaw);
        this.yBodyRot = newYaw;
    }

    // -----------------------------------------------------------------------
    // Visual pitch/roll — the client recomputes them (deltaMovement isn't synced)
    // -----------------------------------------------------------------------
    private void tickRotation() {
        if (this.level().isClientSide) {
            tickClientRotation();
            return;
        }
        // Server: nothing renders here, and deltaMovement is the only input it has. This rough
        // version is kept for subclasses that read flightPitch/flightRoll on the server.
        this.prevFlightPitch = this.flightPitch;
        this.prevFlightRoll = this.flightRoll;

        // isDeadOrDying: the authored death animation owns the corpse pose — the near-vertical
        // drop of a falling death would otherwise clamp flightPitch full nose-down on top of it.
        if (!isFlying() || this.isDeadOrDying() || (isTakingOff() && !applyTiltDuringTakeoff())) {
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
        // Flare: extra nose-up while braking onto the ground, like a bird killing its sink
        // speed. Faster lerp so the gesture reads within the short landing window.
        float pitchLerp = 0.06f;
        if (isLanding()) {
            targetPitch += getFlarePitchUp();
            pitchLerp = 0.15f;
        }
        this.flightPitch = Mth.lerp(pitchLerp, this.flightPitch, targetPitch);

        // Roll: bank into turns, scaled by current speed
        float yawDelta = Mth.wrapDegrees(this.getYRot() - this.yRotO);
        if (Math.abs(yawDelta) < 0.3f) yawDelta = 0f;
        float speedFactor = (float) Math.min(1.0, this.getDeltaMovement().horizontalDistance() * 3.0);
        float targetRoll = Mth.clamp(-yawDelta * 4f * speedFactor, -45f, 45f);
        this.flightRoll = Mth.lerp(0.06f, this.flightRoll, targetRoll);
    }

    /**
     * Client side: deltaMovement is not synced for mobs, so the server formula's inputs are ~0
     * here and the model would fly rigidly level. {@link FlightTilt} works from the actual
     * per-tick position and yaw changes instead, then flightPitch/flightRoll mirror it.
     */
    private void tickClientRotation() {
        // Each creature sways out of step with the others.
        float time = this.tickCount + (getId() * 37) % 400;
        // The yaw change is measured against the tilt's own last sample, not yRotO: subclasses
        // overwrite yRotO mid-tick (the pegasus sets yRotO = yRot while ridden, to stop the body
        // lerping), and the tilt then saw every turn as 0 and never banked.
        float yaw = this.getYRot();
        float yawDelta = Float.isNaN(this.tiltLastYaw) ? 0.0f : Mth.wrapDegrees(yaw - this.tiltLastYaw);
        this.tiltLastYaw = yaw;
        this.flightTilt.tick(this.getX() - this.xo, this.getY() - this.yo, this.getZ() - this.zo,
                yawDelta, isFlightTiltActive(),
                Mth.clamp(getFlightPitchAuthority(), 0.0f, 1.0f), getFlightMaxPitch(),
                isLanding() ? getFlarePitchUp() : 0.0f, Math.max(0.0f, getFlightMaxRoll()), time);
        this.prevFlightPitch = this.flightTilt.pitch(0.0f);
        this.prevFlightRoll = this.flightTilt.roll(0.0f);
        this.flightPitch = this.flightTilt.pitch(1.0f);
        this.flightRoll = this.flightTilt.roll(1.0f);
    }

    /**
     * The spring-driven lean, ticked on the client only (on the server it stays level). Models
     * read {@link FlightTilt#rollLag} and {@link FlightTilt#look} from it for secondary motion:
     * see {@code net.darkblade.deluxelib.client.model.PartLevelling}.
     */
    public FlightTilt flightTilt() {
        return this.flightTilt;
    }

    /**
     * Whether the body leans with the flight at all. False eases pitch and roll back to level.
     * By default: flying, not riding, alive (death animations own the corpse pose), and not
     * taking off when {@link #applyTiltDuringTakeoff()} says the take_off clip owns the pose.
     * Client side.
     */
    protected boolean isFlightTiltActive() {
        return isFlying() && !this.isPassenger() && !this.isDeadOrDying()
                && (!isTakingOff() || applyTiltDuringTakeoff());
    }

    /**
     * How much say the flight path has over the body's pitch, 0 to 1. Return 0 while the
     * playing clip already holds the body's attitude (a dive or climb clip, an authored
     * takeoff or landing): the path's pitch would otherwise be added on top and turn the body
     * past vertical. The roll is unaffected. Evaluated every client tick, so it can depend on
     * synced state; the change eases in through the spring. Default 1.
     */
    protected float getFlightPitchAuthority() { return 1.0f; }

    /**
     * The steepest the flight path may pitch the body right now, degrees. Evaluated every client
     * tick, so it can vary by situation (steeper while swimming or diving, shallower for a
     * heavy creature). Default {@link FlightTilt#CRUISE_MAX_PITCH}.
     */
    protected float getFlightMaxPitch() { return FlightTilt.CRUISE_MAX_PITCH; }

    /**
     * The steepest bank it settles at in the hardest turn, degrees; rolling in, the spring may
     * pass it by a few degrees for a moment. Evaluated every client tick. Lower it for creatures
     * that should not lean like a bird (a horse with a rider: a fast ridden turn would otherwise
     * reach about 49 degrees). Default {@link FlightTilt#MAX_ROLL}.
     */
    protected float getFlightMaxRoll() { return FlightTilt.MAX_ROLL; }

    // -----------------------------------------------------------------------
    // aiStep
    // -----------------------------------------------------------------------
    @Override
    public void aiStep() {
        super.aiStep();
        tickRotation();
        tickFlyingMoving();
        tickGroundMoving();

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
        // The powered descent (seekingGround) keeps a high horizontal speed, so fly_sprint stays
        // on naturally through it — only the landing phase itself forces the non-moving state.
        if (!isFlying() || isTakingOff() || isLanding()) {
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
            // A hover pause is a deliberate multi-second stop, not a mid-flight slowdown —
            // drop the anti-flicker hold so idle_fly appears as soon as the entity parks.
            if (this.flightHovering) this.flyAnimHoldTicks = 0;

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

    /** Server side: drives {@link #isGroundMoving()} — see {@link #DATA_IS_GROUND_MOVING}. */
    private void tickGroundMoving() {
        if (this.level().isClientSide) return;

        final boolean next;
        if (isFlying() || isTakingOff() || isLanding()) {
            // En el aire la bandera de suelo no aplica; el reset evita que al aterrizar se cuente
            // todo el trayecto de vuelo como un desplazamiento de un tick.
            this.groundMovement.reset();
            next = false;
        } else {
            next = this.groundMovement.tick(this, GROUND_MOVE_EPSILON_SQR);
        }

        if (next != this.entityData.get(DATA_IS_GROUND_MOVING)) {
            this.entityData.set(DATA_IS_GROUND_MOVING, next);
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

        /** Ticks since the takeoff began — for time-based {@link #shouldCompleteTakeoff()} overrides. */
        protected int takeoffTicks;

        public TakeoffGoal() {
            // No MOVE flag — does not block ground walking goals
        }

        @Override
        public boolean canUse() {
            return !isFlying() && !isTakingOff() && !isLanding() && groundRestTimer <= 0
                    && !shouldStayGrounded();
        }

        @Override
        public boolean canContinueToUse() {
            return isTakingOff();
        }

        @Override
        public void start() {
            this.takeoffTicks = 0;
            beginTakeoff();
        }

        @Override
        public void tick() {
            ++this.takeoffTicks;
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

        /** Ticks left in the current mid-air hover pause between wander legs. */
        private int hoverTicksRemaining;

        @Override
        public void start() {
            seekingGround = false;
            flightHovering = false;
            this.hoverTicksRemaining = 0;
        }

        @Override
        public void tick() {
            if (isTakingOff()) return;

            if (seekingGround) {
                tickSeekGround();
                return;
            }

            // Time to land? Descend under power toward the ground.
            if (flightDurationTimer >= maxFlightTicks) {
                seekingGround = true;
                flightHovering = false;
                getNavigation().stop();
                return;
            }

            // Normal flight rhythm: fly a leg (fly_sprint) → hover a beat (idle_fly) → next leg.
            if (!getNavigation().isDone()) {
                return; // en route
            }
            if (this.hoverTicksRemaining > 0) {
                this.hoverTicksRemaining--;
                // Hold position: bleed off residual drift so the hover reads as stationary.
                Vec3 m = getDeltaMovement();
                setDeltaMovement(m.x * 0.6, m.y * 0.6, m.z * 0.6);
                if (this.hoverTicksRemaining == 0) {
                    flightHovering = false;
                    Vec3 target = findFlightWanderTarget();
                    if (target != null) {
                        getNavigation().moveTo(target.x, target.y, target.z, 1.0);
                    }
                }
                return;
            }
            // Just arrived (or previous target failed) — pause here before the next leg.
            flightHovering = true;
            this.hoverTicksRemaining = computeFlightHoverTicks();
        }

        /**
         * Powered descent: keeps flying forward along the current heading — the sustained
         * horizontal speed keeps the animation hysteresis in the moving state, so fly_sprint
         * plays all the way down, like a bird swooping in to land. Sink rate is proportional
         * to remaining altitude so the approach eases in. Hands off to {@link LandingGoal}
         * once within {@link #getLandingApproachAltitude()} blocks of terrain.
         *
         * <p>Velocity is applied directly instead of via FlyingPathNavigation because a nav
         * target below the entity forces FlyingMoveControl into an {@code atan2(0, 0)} yaw spin.
         */
        private void tickSeekGround() {
            double groundY = findGroundY(getX(), getZ());
            double distToGround = getY() - groundY;

            if (distToGround <= getLandingApproachAltitude()) {
                seekingGround = false;
                beginLanding();
                return;
            }

            double forward = getDescentForwardSpeed();
            double maxSink = getLandingDescentSpeed() * 2.0;
            double sink = Mth.clamp(distToGround * 0.03, getLandingDescentSpeed(), maxSink);
            if (horizontalCollision) {
                // Obstacle ahead: veer away, slow down, and drop at full rate to clear it.
                setYRot(getYRot() + 15.0f);
                forward *= 0.4;
                sink = maxSink;
            }
            float yawRad = (float) Math.toRadians(getYRot());
            setDeltaMovement(-Math.sin(yawRad) * forward, -sink, Math.cos(yawRad) * forward);
        }
    }

    // -----------------------------------------------------------------------
    // LandingGoal
    // -----------------------------------------------------------------------
    protected class LandingGoal extends Goal {

        /** Ticks since the landing began — drives the {@link #getMaxLandingTicks()} safety. */
        protected int landingTicks;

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
        public void start() {
            this.landingTicks = 0;
        }

        @Override
        public void tick() {
            ++this.landingTicks;
            Vec3 motion = getDeltaMovement();
            double descentSpeed = computeDescentSpeed();
            setDeltaMovement(motion.x * 0.9, descentSpeed, motion.z * 0.9);

            if (this.landingTicks >= getMaxLandingTicks() || shouldCompleteLanding()) {
                completeLanding();
            }
        }

        private double computeDescentSpeed() {

            double distToGround = getY() - findGroundY(getX(), getZ());
            return -Math.max(0.03, Math.min(getLandingDescentSpeed(), distToGround * 0.06));
        }

        /**
         * Override to delay completion until a landing animation finishes.
         * Default: completes on physical ground contact, on water contact (collision flags never
         * fire on fluids — without this a water touchdown bobs in landing state forever), or when
         * terrain is closer than a step (collision flags can miss a tick while the flare's glide
         * momentum skims the entity across uneven ground).
         */
        protected boolean shouldCompleteLanding() {
            if (onGround() || verticalCollision || isInWater()) {
                return true;
            }
            return getY() - findGroundY(getX(), getZ()) < 0.1;
        }
    }
}
