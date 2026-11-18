package net.darkblade.deluxelib.entity.ai.goal;

import net.darkblade.deluxelib.anim.Animatable;
import net.darkblade.deluxelib.anim.MobAnimator;
import net.darkblade.deluxelib.entity.ai.pathing.DirectionalMoveControl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import com.mojang.logging.LogUtils;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.EnumSet;
import java.util.function.BiFunction;
import java.util.function.Predicate;

/**
 * Repeating chase -> guard (orbit at range) -> engage (close in, attack) -> guard cycle.
 * Replaces a plain melee chase with a duelist rhythm: strike once, retreat to guard
 * distance, circle, strike again.
 */
public class GuardedMeleeAttackGoal extends Goal {
    private enum Phase { CHASE, GUARD, ENGAGE }

    private final Mob mob;
    private final Animatable<?> animatable;
    private final double speed;

    private float attackReach = 3.0F;
    private float attackFacingToleranceDeg = 20.0F;
    private float guardDistance = 6.0F;
    private int minGuardTicks = 40;
    private int maxGuardTicks = 80;
    private int attackCooldownTicks = 0;

    private Predicate<LivingEntity> attackCondition = t -> true;
    /** Returns how many ticks the mob stays exposed (shield down) after this attack, matching
     *  whichever attack animation was actually played. */
    private BiFunction<LivingEntity, MobAnimator<?>, Integer> onAttackAction = (t, a) -> 10;

    private Phase phase = Phase.CHASE;
    private int guardTicksRemaining = 0;
    private int guardElapsedTicks = 0;
    private int strafeDir = 1;
    private double strafeAngle = 0.0;
    private double lastTargetX = 0.0;
    private double lastTargetZ = 0.0;
    private int repathCooldown = 0;
    private int postAttackDelay = 0;
    private boolean recoveringFromAttack = false;
    private int attackInterval = 0;
    private int currentCooldownTicks = 0;

    /** Names of attack animations to watch — if set, recovery ends the instant none of them are
     *  still playing (ground truth) instead of relying purely on a guessed tick count. */
    private String[] attackAnimationNames = new String[0];

    private @Nullable DirectionalMoveControl<?> ownMoveControl = null;
    private boolean warnedForeignMoveControl = false;

    private static final int RAISE_GUARD_TICKS = 6;
    private static final Logger LOGGER = LogUtils.getLogger();

    public GuardedMeleeAttackGoal(@NotNull Mob mob, double speed) {
        if (!(mob instanceof Animatable<?> a)) {
            throw new IllegalArgumentException(mob.getClass().getName() + " must implement Animatable");
        }
        this.mob = mob;
        this.animatable = a;
        this.speed = speed;
        this.setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    /**
     * The mob's own move control. {@link Mob#getMoveControl()} returns the VEHICLE's control while
     * the mob rides another Mob (grabbed by a cyclops, clamped by a lion...), so it is only read
     * while unmounted and cached; while mounted the cached one is used. Never throws: a foreign
     * control (another mod swapped it, or it was never resolved) just turns these calls into no-ops.
     */
    private @Nullable DirectionalMoveControl<?> moveControl() {
        if (!this.mob.isPassenger()) {
            if (this.mob.getMoveControl() instanceof DirectionalMoveControl<?> mc) {
                this.ownMoveControl = mc;
            } else if (!this.warnedForeignMoveControl) {
                this.warnedForeignMoveControl = true;
                LOGGER.warn("{} is not using a DirectionalMoveControl; guarded melee will not steer it",
                        this.mob.getClass().getName());
            }
        }
        return this.ownMoveControl;
    }

    private void setStrafeFacing(@Nullable LivingEntity target) {
        DirectionalMoveControl<?> mc = this.moveControl();
        if (mc != null) mc.setStrafeFacing(target);
    }

    private void faceTarget(@NotNull LivingEntity target) {
        DirectionalMoveControl<?> mc = this.moveControl();
        if (mc != null) mc.faceTarget(target);
    }

    /** Without a usable move control there is no facing gate: attack on reach alone. */
    private boolean isFacing(@NotNull LivingEntity target, float toleranceDegrees) {
        DirectionalMoveControl<?> mc = this.moveControl();
        return mc == null || mc.isFacing(target, toleranceDegrees);
    }

    public @NotNull GuardedMeleeAttackGoal reach(float blocks) {
        this.attackReach = blocks;
        return this;
    }

    public @NotNull GuardedMeleeAttackGoal guardDistance(float blocks) {
        this.guardDistance = blocks;
        return this;
    }

    public @NotNull GuardedMeleeAttackGoal guardDuration(int minTicks, int maxTicks) {
        this.minGuardTicks = minTicks;
        this.maxGuardTicks = maxTicks;
        return this;
    }

    public @NotNull GuardedMeleeAttackGoal cooldown(int ticks) {
        this.attackCooldownTicks = ticks;
        return this;
    }

    /** Max yaw error (degrees) to the target allowed when an attack fires. In reach but
     *  misaligned, the mob keeps turning instead of swinging — narrow thrust hitboxes fire
     *  along the body yaw, so an unaligned swing whiffs even on a stationary victim. */
    public @NotNull GuardedMeleeAttackGoal attackFacingTolerance(float degrees) {
        this.attackFacingToleranceDeg = degrees;
        return this;
    }

    public @NotNull GuardedMeleeAttackGoal attackCondition(@NotNull Predicate<LivingEntity> condition) {
        this.attackCondition = condition;
        return this;
    }

    /** {@code action} performs the hit and returns a safety-net upper bound, in ticks, for how
     *  long to stay exposed afterward — only matters if {@link #attackAnimationNames} isn't set,
     *  or as a cap in case the animation never reports itself as stopped. */
    public @NotNull GuardedMeleeAttackGoal onAttack(@NotNull BiFunction<LivingEntity, MobAnimator<?>, Integer> action) {
        this.onAttackAction = action;
        return this;
    }

    /** Names of the attack animation(s) that {@link #onAttack} can trigger. When set, the mob
     *  stays exposed (no shield) until none of them are playing anymore — the real animation
     *  state, not a guessed duration — so the post-attack window can never drift out of sync
     *  with what's actually on screen. */
    public @NotNull GuardedMeleeAttackGoal attackAnimations(@NotNull String... names) {
        this.attackAnimationNames = names;
        return this;
    }

    /** True while orbiting the target at guard distance (any sub-phase, including the raise beat). */
    public boolean isGuarding() {
        return this.phase == Phase.GUARD;
    }

    /** True for the first few ticks of the guard phase, before strafing starts. */
    public boolean isRaisingGuard() {
        return this.phase == Phase.GUARD && this.guardElapsedTicks < RAISE_GUARD_TICKS;
    }

    /** +1 = strafing right, -1 = strafing left. Only meaningful while {@link #isGuarding()}. */
    public int getStrafeDirection() {
        return this.strafeDir;
    }

    @Override
    public boolean canUse() {
        // Mounted (carried by another mob): the vehicle owns movement, so the chase/guard/engage
        // dance can't run. The goal stops and restarts cleanly once the mob is dismounted.
        if (this.mob.isPassenger()) {
            return false;
        }
        LivingEntity target = this.mob.getTarget();
        return target != null && target.isAlive();
    }

    @Override
    public boolean canContinueToUse() {
        return this.canUse();
    }

    @Override
    public void start() {
        this.phase = Phase.CHASE;
        this.attackInterval = 0;
        this.currentCooldownTicks = 0;
        this.repathCooldown = 0;
        this.postAttackDelay = 0;
        this.recoveringFromAttack = false;
        this.setStrafeFacing(null);
        this.mob.setAggressive(true);
    }

    @Override
    public void stop() {
        // Like getMoveControl, getNavigation hands back the VEHICLE's navigation while mounted:
        // stopping it would freeze whatever mob is carrying this one.
        if (!this.mob.isPassenger()) {
            this.mob.getNavigation().stop();
        }
        this.phase = Phase.CHASE;
        this.setStrafeFacing(null);
        this.mob.setAggressive(false);
    }

    @Override
    public void tick() {
        LivingEntity target = this.mob.getTarget();
        if (target == null) {
            return;
        }

        // Stance broken (poise/guard break): freeze in place but HOLD the guard phase, so guard is
        // armed the whole time. The stagger clip chains straight back into the guard cycle via its
        // nextAnimation the instant it ends — no CHASE beat, no gap where the shield drops to rest
        // and raises a second time. Skips the raise-guard beat so recovery is a clean continuation.
        if (this.animatable.animator().isStaggering()) {
            this.phase = Phase.GUARD;
            this.guardElapsedTicks = RAISE_GUARD_TICKS;
            this.guardTicksRemaining = Math.max(this.guardTicksRemaining, RAISE_GUARD_TICKS + 10);
            this.mob.getNavigation().stop();
            this.setStrafeFacing(target);
            return;
        }

        this.mob.getLookControl().setLookAt(target, 30.0F, 30.0F);
        if (this.phase == Phase.GUARD) {
            this.faceTarget(target);
        }

        if (this.attackInterval > 0) this.attackInterval--;
        if (this.currentCooldownTicks > 0) this.currentCooldownTicks--;
        if (this.repathCooldown > 0) this.repathCooldown--;

        double dx = target.getX() - this.mob.getX();
        double dz = target.getZ() - this.mob.getZ();
        double horizDistSqr = dx * dx + dz * dz;

        switch (this.phase) {
            case CHASE -> this.tickChase(target, horizDistSqr);
            case GUARD -> this.tickGuard(target, horizDistSqr);
            case ENGAGE -> this.tickEngage(target, horizDistSqr);
        }
    }

    private void tickChase(@NotNull LivingEntity target, double horizDistSqr) {
        if (horizDistSqr <= (double) (this.guardDistance * this.guardDistance)) {
            this.enterGuard(target, false);
            return;
        }
        if (this.repathCooldown <= 0) {
            this.mob.getNavigation().moveTo(target, this.speed);
            this.repathCooldown = 6;
        }
    }

    /**
     * @param quickReturn true when coming straight out of an attack: the shield was never fully
     *                    lowered, so skip the raise-guard beat and use a shorter, snappier guard
     *                    window instead of a fresh full-length one — keeps the duelist rhythm
     *                    from stalling into a long passive circling phase after every hit.
     */
    private void enterGuard(@NotNull LivingEntity target, boolean quickReturn) {
        this.phase = Phase.GUARD;
        this.guardElapsedTicks = quickReturn ? RAISE_GUARD_TICKS : 0;
        this.repathCooldown = 0;
        this.mob.getNavigation().stop();
        this.setStrafeFacing(target);
        this.strafeDir = this.mob.getRandom().nextBoolean() ? 1 : -1;
        int minTicks = quickReturn ? Math.max(1, this.minGuardTicks / 2) : this.minGuardTicks;
        int maxTicks = quickReturn ? Math.max(minTicks, this.maxGuardTicks / 2) : this.maxGuardTicks;
        this.guardTicksRemaining = minTicks
                + (maxTicks > minTicks ? this.mob.getRandom().nextInt(maxTicks - minTicks + 1) : 0);
        double dx = this.mob.getX() - target.getX();
        double dz = this.mob.getZ() - target.getZ();
        this.strafeAngle = Math.atan2(dz, dx);
        this.lastTargetX = target.getX();
        this.lastTargetZ = target.getZ();
    }

    /**
     * Tracks the target's recent lateral movement (relative to the mob's own facing) and steers
     * {@link #strafeDir} to match it, so the mob's circling direction echoes which way the player
     * is actually stepping instead of holding whatever direction was randomly picked at the start
     * of the guard phase. Small/noisy movement is ignored (deadzone) so it doesn't flicker between
     * guard_left/guard_right when the player is mostly standing still.
     */
    private void updateStrafeDirection(@NotNull LivingEntity target) {
        double dx = target.getX() - this.mob.getX();
        double dz = target.getZ() - this.mob.getZ();
        double distHoriz = Math.sqrt(dx * dx + dz * dz);
        if (distHoriz > 1.0E-4) {
            double forwardX = dx / distHoriz;
            double forwardZ = dz / distHoriz;
            double rightX = -forwardZ;
            double rightZ = forwardX;
            double lateral = (target.getX() - this.lastTargetX) * rightX + (target.getZ() - this.lastTargetZ) * rightZ;
            if (Math.abs(lateral) > 0.05) {
                this.strafeDir = lateral > 0 ? -1 : 1;
            }
        }
        this.lastTargetX = target.getX();
        this.lastTargetZ = target.getZ();
    }

    private void tickGuard(@NotNull LivingEntity target, double horizDistSqr) {
        this.guardElapsedTicks++;
        this.guardTicksRemaining--;
        if (this.guardTicksRemaining <= 0) {
            this.phase = Phase.ENGAGE;
            this.setStrafeFacing(null);
            this.repathCooldown = 0;
            return;
        }

        double fleeDistance = this.guardDistance * 1.5;
        if (horizDistSqr > fleeDistance * fleeDistance) {
            this.phase = Phase.CHASE;
            this.setStrafeFacing(null);
            this.repathCooldown = 0;
            return;
        }

        if (this.repathCooldown <= 0) {
            this.updateStrafeDirection(target);
            if (this.guardElapsedTicks >= RAISE_GUARD_TICKS) {
                // Right after an attack the mob is at melee range, well inside guardDistance.
                // While it's still too CLOSE, hold the lateral angle fixed (pure retreat, no
                // sideways drift) and move a bit briskly. If instead it's too FAR (target backed
                // away), that's normal closing-in, not a "create space" retreat — keep the slow
                // shuffle pace, same as ordinary lateral stepping.
                boolean tooClose = Math.sqrt(horizDistSqr) < this.guardDistance - 1.0;
                if (!tooClose) {
                    this.strafeAngle += this.strafeDir * 0.15;
                }
                double ox = target.getX() + Math.cos(this.strafeAngle) * this.guardDistance;
                double oz = target.getZ() + Math.sin(this.strafeAngle) * this.guardDistance;
                double moveSpeed = tooClose ? this.speed * 0.28 : this.speed * 0.12;
                this.mob.getNavigation().moveTo(ox, target.getY(), oz, moveSpeed);
            }
            this.repathCooldown = 8;
        }
    }

    /** True if any configured attack animation is still actually playing. With no names
     *  configured, falls back to false (pure tick-count recovery). */
    private boolean isAttackAnimationPlaying() {
        if (this.attackAnimationNames.length == 0) {
            return false;
        }
        MobAnimator<?> animator = this.animatable.animator();
        for (String name : this.attackAnimationNames) {
            if (animator.isPlaying(name)) {
                return true;
            }
        }
        return false;
    }

    private void tickEngage(@NotNull LivingEntity target, double horizDistSqr) {
        // Shield doesn't snap back up mid-swing — stay exposed (ENGAGE, not GUARD) until the
        // attack animation has actually finished playing (ground truth via the animator, not a
        // guessed duration that can drift out of sync), so the player can actually punish the
        // opening instead of every retaliation getting blocked the instant the attack fires.
        // postAttackDelay still ticks down as a safety-net cap in case the animation never
        // reports itself as stopped.
        if (this.recoveringFromAttack) {
            if (this.postAttackDelay > 0) {
                this.postAttackDelay--;
            }
            if (!this.isAttackAnimationPlaying() || this.postAttackDelay <= 0) {
                this.recoveringFromAttack = false;
                this.enterGuard(target, true);
            }
            return;
        }

        double reachSqr = (double) (this.attackReach * this.attackReach);
        double dy = Math.abs(target.getY() - this.mob.getY());

        if (horizDistSqr <= reachSqr && dy <= 1.5) {
            this.mob.getNavigation().stop();
            // Attack gating: with navigation stopped the move control is idle, so keep turning
            // here, and only release the swing once the body is aligned within tolerance. The
            // wait is 1-3 ticks at combat turn speed — invisible in game, but it's the difference
            // between a thrust that tracks its victim and one that whiffs a few degrees wide.
            this.faceTarget(target);
            if (this.isFacing(target, this.attackFacingToleranceDeg)) {
                this.tryAttack(target);
            }
            return;
        }

        double giveUpDistance = this.guardDistance * 2.0;
        if (horizDistSqr > giveUpDistance * giveUpDistance) {
            this.phase = Phase.CHASE;
            this.repathCooldown = 0;
            return;
        }

        if (this.repathCooldown <= 0) {
            this.mob.getNavigation().moveTo(target, this.speed);
            this.repathCooldown = 6;
        }
    }

    private void tryAttack(@NotNull LivingEntity target) {
        if (this.attackInterval <= 0 && this.currentCooldownTicks <= 0 && this.attackCondition.test(target)) {
            this.attackInterval = 20;
            this.currentCooldownTicks = this.attackCooldownTicks;
            this.mob.swing(InteractionHand.MAIN_HAND);
            Integer recoveryTicks = this.onAttackAction.apply(target, this.animatable.animator());
            // +10 tick margin on the safety net — the real signal is isAttackAnimationPlaying(),
            // this cap only kicks in if that never reports false.
            this.postAttackDelay = Math.max(1, recoveryTicks != null ? recoveryTicks : 10) + 10;
            this.recoveringFromAttack = true;
        }
    }
}
