package net.darkblade.deluxelib.entity.ai.pathing;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.control.MoveControl;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

public class DirectionalMoveControl<T extends Mob> extends MoveControl {
    /** Proportional-turn gain: each tick the yaw closes this fraction of the remaining error
     *  (capped by the active turn speed). Fast when far off target, easing out as it aligns —
     *  never a constant-rate grind, never a snap. */
    private static final float TURN_GAIN = 0.35F;

    /** A capped turn rate gives the mob a minimum turning radius r = v/ω. When the steer point
     *  sits inside that radius the mob physically cannot point at it and settles into a stable
     *  orbit around it (pure-pursuit tail chase) — the classic "runs in circles around its
     *  target". The fix is a distance-adaptive floor on the turn rate: ω must be at least v/d
     *  (times this margin, so the mob spirals IN instead of holding the marginal circle). Far
     *  away the floor is tiny and the configured cinematic turn speeds rule; up close it grows
     *  exactly as much as geometry demands. */
    private static final float ORBIT_MARGIN = 1.5F;
    /** Ceiling on the adaptive floor so a point-blank steer point can never whip the body around
     *  in one tick. The residual orbit radius this leaves (v / 45°-per-tick, well under a block
     *  at any sane mob speed) is far inside melee range, so convergence is not compromised. */
    private static final float ADAPTIVE_TURN_CAP = 45.0F;

    /** Yaw error below which speed is never penalized. Tick-to-tick path-node kinks are small
     *  (<~20°) — penalizing speed on those is what produced the historical stutter-step zigzag,
     *  so they must stay entirely inside the free zone. Above this, the mob genuinely needs to
     *  turn, and holding full sprint through the turn is what widens it into an orbit. */
    private static final float SPEED_CUT_START = 30.0F;
    /** Speed floor while turning hard — the mob leans into the turn, never stops dead. */
    private static final float MIN_SPEED_SCALE = 0.4F;

    /** Lookahead for the {@link PathCarrot} steer point, in ticks of current travel: the carrot
     *  sits {@code v * LOOKAHEAD_TICKS} blocks ahead along the path, clamped below. Faster travel
     *  needs a further carrot or the ±atan(kink/L) wiggle of the underlying node grid shows. */
    private static final double LOOKAHEAD_TICKS = 5.0;
    private static final double LOOKAHEAD_MIN = 2.0;
    private static final double LOOKAHEAD_MAX = 6.0;

    private final PathCarrot carrot = new PathCarrot();

    private float turnSpeed       = 7.0F;
    private float combatTurnSpeed = 0.0F; // 0 = same as turnSpeed
    /** Within this distance of a live attack target (with line of sight), the body faces the
     *  TARGET instead of the current path waypoint. Path nodes are rounded to block centres and
     *  almost never line up exactly with the target, so without this a melee mob arrives at
     *  strike range facing a few degrees off — enough for narrow thrust hitboxes to whiff on a
     *  stationary player. 0 disables. */
    private double faceLockRadius = 4.0;

    /** When set, body yaw faces this entity directly instead of the move waypoint, while still
     *  travelling toward the waypoint sideways. Used for combat strafing/orbiting. */
    private LivingEntity strafeFacing = null;

    private boolean wasSteering = false;

    public DirectionalMoveControl(@NotNull T mob) {
        super(mob);
    }

    public @NotNull DirectionalMoveControl<T> setTurnSpeed(float degreesPerTick) {
        this.turnSpeed = degreesPerTick;
        return this;
    }

    /** Faster turn speed used when mob.isAggressive() is true. 0 = same as turnSpeed. */
    public @NotNull DirectionalMoveControl<T> setCombatTurnSpeed(float degreesPerTick) {
        this.combatTurnSpeed = degreesPerTick;
        return this;
    }

    /** @see #faceLockRadius */
    public @NotNull DirectionalMoveControl<T> setFaceLockRadius(double blocks) {
        this.faceLockRadius = blocks;
        return this;
    }

    /** True when the body yaw is within {@code toleranceDegrees} of pointing at {@code target}.
     *  Attack goals gate narrow strikes on this so a thrust never fires misaligned. */
    public boolean isFacing(@NotNull LivingEntity target, float toleranceDegrees) {
        float targetYaw = yawTo(this.mob.getX(), this.mob.getZ(), target.getX(), target.getZ());
        return Math.abs(Mth.wrapDegrees(targetYaw - this.mob.getYRot())) <= toleranceDegrees;
    }

    /** Non-null = strafe mode: body keeps facing {@code target} while the mob travels sideways
     *  toward whatever waypoint navigation set. Null = normal forward-facing movement. */
    public void setStrafeFacing(@Nullable LivingEntity target) {
        this.strafeFacing = target;
    }

    /** Turns the body toward {@code target} at the controller's turn speed, independent of any
     *  pending move waypoint. Safe to call every tick even while stationary — keeps yRot in sync
     *  with where the mob is actually looking, so body-rotation logic that follows yRot while
     *  moving and yHeadRot while still doesn't fight itself between the two. */
    public void faceTarget(@NotNull LivingEntity target) {
        float targetYaw = yawTo(this.mob.getX(), this.mob.getZ(), target.getX(), target.getZ());
        this.mob.setYRot(turnToward(this.mob.getYRot(), targetYaw, 0.0F, this.activeTurnSpeed()));
    }

    @Override
    public void tick() {
        // A fresh move order picks its turn direction shortest-path from yRot — but while the mob
        // stood idle only yHeadRot/yBodyRot were being driven (look + body controls), so yRot can
        // be arbitrarily stale. Deciding from stale yRot is how a mob the player sees facing left
        // of its target sets off turning right, sweeping the long way round. Start each manoeuvre
        // from the heading that's actually on screen.
        boolean steering = this.operation == Operation.MOVE_TO;
        if (steering && !this.wasSteering) {
            this.mob.setYRot(Mth.wrapDegrees(this.mob.yBodyRot));
        }
        this.wasSteering = steering;

        if (this.strafeFacing != null && this.operation == Operation.MOVE_TO) {
            this.tickStrafe();
            return;
        }
        if (this.operation == Operation.MOVE_TO) {
            double dx = this.wantedX - this.mob.getX();
            double dz = this.wantedZ - this.mob.getZ();
            double dy = this.wantedY - this.mob.getY();
            double distSqr   = dx * dx + dz * dz;           // horizontal only — used for turning
            double dist3DSqr = distSqr + dy * dy;            // 3D — used for "arrived" check

            if (dist3DSqr < 2.5E-7) {                        // vanilla arrived threshold
                this.mob.setSpeed(0.0F);
                this.operation = Operation.WAIT;
                return;
            }

            if (distSqr > 1e-7) {
                // Combat face-lock: close to a visible target, steer at the TARGET, not the
                // path — locomotion follows the body yaw, so this doubles as the final
                // approach correction that lines narrow melee hitboxes up with the victim.
                // Otherwise steer at the string-pulled lookahead point sliding along the path
                // (see PathCarrot) — one continuous steer source, no mode switching — falling
                // back to the raw wanted position only when no live path exists (direct
                // setWantedPosition callers).
                LivingEntity lock = combatFaceLock();
                double steerX;
                double steerZ;
                if (lock != null) {
                    steerX = lock.getX();
                    steerZ = lock.getZ();
                } else {
                    double v = this.mob.getDeltaMovement().horizontalDistance();
                    double lookahead = Mth.clamp(v * LOOKAHEAD_TICKS, LOOKAHEAD_MIN, LOOKAHEAD_MAX);
                    Vec3 carrotPoint = this.carrot.steerPoint(this.mob, lookahead);
                    if (carrotPoint != null) {
                        steerX = carrotPoint.x;
                        steerZ = carrotPoint.z;
                    } else {
                        steerX = this.wantedX;
                        steerZ = this.wantedZ;
                    }
                }
                double sdx = steerX - this.mob.getX();
                double sdz = steerZ - this.mob.getZ();

                float targetYaw = yawTo(this.mob.getX(), this.mob.getZ(), steerX, steerZ);
                float error = Mth.wrapDegrees(targetYaw - this.mob.getYRot());
                // Adaptive floor (see ORBIT_MARGIN): guarantee the turn rate geometry requires
                // for this speed and distance, or the mob orbits the steer point forever.
                float minTurn = this.requiredTurnRate(sdx * sdx + sdz * sdz);
                float maxTurn = Math.max(this.activeTurnSpeed(), minTurn);
                this.mob.setYRot(turnToward(this.mob.getYRot(), targetYaw, minTurn, maxTurn));

                // Speed–turn coupling: full speed through path-node kinks (< SPEED_CUT_START),
                // easing down toward the floor as the needed turn sharpens. Holding sprint while
                // badly misaligned is the other half of the orbit failure mode — a runner whose
                // steer point is 90° off its nose must brake into the turn, not carve a circle
                // around it at full tilt.
                double baseSpeed = this.mob.getAttributeValue(Attributes.MOVEMENT_SPEED);
                this.mob.setSpeed((float) (this.speedModifier * baseSpeed) * curvatureSpeedScale(error));
            } else {
                // Horizontally aligned with waypoint but Y still pending (e.g. climbing a step) —
                // keep full speed so the vanilla step-up physics can push the entity up.
                double baseSpeed = this.mob.getAttributeValue(Attributes.MOVEMENT_SPEED);
                this.mob.setSpeed((float) (this.speedModifier * baseSpeed));
            }

            if (this.mob.getNavigation().isDone()) {
                this.mob.setSpeed(0.0F);
                this.operation = Operation.WAIT;
            }
        } else {
            this.mob.setSpeed(0.0F);
        }
    }

    /** Body faces {@link #strafeFacing} directly; horizontal velocity is driven straight at the
     *  waypoint regardless of facing, so the mob can sidestep without turning away from its target. */
    private void tickStrafe() {
        double dx = this.wantedX - this.mob.getX();
        double dz = this.wantedZ - this.mob.getZ();
        double dy = this.wantedY - this.mob.getY();
        double distSqr   = dx * dx + dz * dz;
        double dist3DSqr = distSqr + dy * dy;

        Vec3 motion = this.mob.getDeltaMovement();

        if (dist3DSqr < 2.5E-7) {
            this.mob.setDeltaMovement(0.0, motion.y, 0.0);
            this.operation = Operation.WAIT;
            return;
        }

        float facingYaw = yawTo(this.mob.getX(), this.mob.getZ(), this.strafeFacing.getX(), this.strafeFacing.getZ());
        this.mob.setYRot(turnToward(this.mob.getYRot(), facingYaw, 0.0F, this.activeTurnSpeed()));

        double dist = Math.sqrt(distSqr);
        if (dist > 1.0E-4) {
            double baseSpeed = this.mob.getAttributeValue(Attributes.MOVEMENT_SPEED) * this.speedModifier;
            double vx = dx / dist * baseSpeed;
            double vz = dz / dist * baseSpeed;
            this.mob.setDeltaMovement(vx, motion.y, vz);
        }

        if (this.mob.getNavigation().isDone()) {
            this.mob.setDeltaMovement(0.0, motion.y, 0.0);
            this.operation = Operation.WAIT;
        }
    }

    /** The entity the body should steer at instead of the path, or null when face-lock
     *  doesn't apply (disabled, no live target, out of range, or no line of sight — the LoS
     *  gate keeps the mob following its path around obstacles instead of hugging a wall). */
    private @Nullable LivingEntity combatFaceLock() {
        if (this.faceLockRadius <= 0) return null;
        LivingEntity target = this.mob.getTarget();
        if (target == null || !target.isAlive()) return null;
        if (this.mob.distanceToSqr(target) > this.faceLockRadius * this.faceLockRadius) return null;
        if (!this.mob.getSensing().hasLineOfSight(target)) return null;
        return target;
    }

    /** Combat turn speed engages whenever the mob has a live attack target. The vanilla
     *  aggressive flag alone doesn't cut it: only vanilla-style goals ever call setAggressive,
     *  so brain/behavior-driven mobs (Cortex etc.) chased at walking turn rates and their
     *  configured combatTurnSpeed was dead config. */
    private float activeTurnSpeed() {
        if (this.combatTurnSpeed <= 0) return this.turnSpeed;
        if (this.mob.isAggressive()) return this.combatTurnSpeed;
        LivingEntity target = this.mob.getTarget();
        return target != null && target.isAlive() ? this.combatTurnSpeed : this.turnSpeed;
    }

    /** Minimum turn rate (deg/tick) that keeps the mob from orbiting a steer point at the given
     *  squared horizontal distance: ω ≥ v/d, with {@link #ORBIT_MARGIN} on top so the pursuit
     *  spiral actually closes. Uses the mob's real per-tick velocity, so a mob that has slowed
     *  (or stands still) demands nothing extra and keeps its cinematic wide turns. */
    private float requiredTurnRate(double steerDistSqr) {
        double v = this.mob.getDeltaMovement().horizontalDistance();
        if (v < 1.0E-3) return 0.0F;
        double d = Math.sqrt(steerDistSqr);
        if (d < 1.0E-3) return ADAPTIVE_TURN_CAP;
        return (float) Math.min(Math.toDegrees(v / d) * ORBIT_MARGIN, ADAPTIVE_TURN_CAP);
    }

    /** 1.0 through ordinary path kinks, then linear down to {@link #MIN_SPEED_SCALE} as the yaw
     *  error grows from {@link #SPEED_CUT_START}° to 90°. Continuous at the threshold, so there
     *  is no speed pop when a turn crosses into the penalized range. */
    private static float curvatureSpeedScale(float errorDegrees) {
        float abs = Math.abs(errorDegrees);
        if (abs <= SPEED_CUT_START) return 1.0F;
        float t = (abs - SPEED_CUT_START) / (90.0F - SPEED_CUT_START);
        return Mth.clamp(1.0F - t * (1.0F - MIN_SPEED_SCALE), MIN_SPEED_SCALE, 1.0F);
    }

    private static float yawTo(double fromX, double fromZ, double toX, double toZ) {
        return (float) (Mth.atan2(toZ - fromZ, toX - fromX) * (180.0 / Math.PI)) - 90.0F;
    }

    /** P-controller turn: closes {@link #TURN_GAIN} of the remaining error per tick, clamped to
     *  [{@code minStep}, {@code maxStep}]. The gain converges exponentially — quick from far off,
     *  settling gently near zero — while {@code minStep} (the anti-orbit floor) guarantees the
     *  step never falls below what pursuit geometry requires. Never oversteps the target: the
     *  step is also capped at the remaining error itself. */
    private static float turnToward(float current, float target, float minStep, float maxStep) {
        float error = Mth.wrapDegrees(target - current);
        float step = Math.min(Math.abs(error), Mth.clamp(Math.abs(error) * TURN_GAIN, minStep, maxStep));
        return current + Math.copySign(step, error);
    }
}
