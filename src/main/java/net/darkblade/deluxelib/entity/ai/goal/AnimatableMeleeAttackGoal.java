package net.darkblade.deluxelib.entity.ai.goal;

import net.darkblade.deluxelib.anim.Animatable;
import net.darkblade.deluxelib.anim.MobAnimator;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import org.jetbrains.annotations.NotNull;

import java.util.function.BiConsumer;
import java.util.function.Predicate;


public class AnimatableMeleeAttackGoal extends MeleeAttackGoal {
    private final Animatable animatable;

    private Predicate<LivingEntity> attackCondition = t -> true;
    private BiConsumer<LivingEntity, MobAnimator<?>> onAttackAction = (t, a) -> {};
    private int attackCooldownTicks = 0;

    private int attackInterval = 0;
    private int currentCooldownTicks = 0;
    private float attackReach = -1.0F;
    private float stopDistance = -1.0F;

    public AnimatableMeleeAttackGoal(@NotNull PathfinderMob mob, double speed, boolean followEvenIfNotSeen) {
        super(mob, speed, followEvenIfNotSeen);
        if (!(mob instanceof Animatable a)) {
            throw new IllegalArgumentException(mob.getClass().getName() + " must implement Animatable");
        }
        this.animatable = a;
    }

    public @NotNull AnimatableMeleeAttackGoal attackCondition(@NotNull Predicate<LivingEntity> condition) {
        this.attackCondition = condition;
        return this;
    }

    public @NotNull AnimatableMeleeAttackGoal onAttack(@NotNull BiConsumer<LivingEntity, MobAnimator<?>> action) {
        this.onAttackAction = action;
        return this;
    }

    public @NotNull AnimatableMeleeAttackGoal cooldown(int ticks) {
        this.attackCooldownTicks = ticks;
        return this;
    }

    public @NotNull AnimatableMeleeAttackGoal reach(float blocks) {
        this.attackReach = blocks;
        return this;
    }

    /**
     * How close the mob walks in before it stops pathing, if that should differ from {@link
     * #reach(float)}. Defaults to the reach, which is the right answer whenever a mob's strike range
     * and its comfortable standing distance are the same number.
     *
     * <p>They come apart on anything long-headed. Reach is measured centre to centre, so on a mob
     * whose muzzle hangs well past its own hitbox the reach that makes the bite land is much larger
     * than the distance the animal should stand at — and driving the stop off that same generous
     * number parks it a body-length short of a target it is happily biting at. Setting this smaller
     * lets it close the gap while the bite keeps its longer range.
     *
     * <p>Values below what the two hitboxes physically allow are harmless: the mob simply presses as
     * close as collision permits and the test stays satisfied. Values above the reach are pointless
     * rather than wrong — the mob would stop before it could attack.
     */
    public @NotNull AnimatableMeleeAttackGoal stopDistance(float blocks) {
        this.stopDistance = blocks;
        return this;
    }

    @Override
    public void start() {
        super.start();
        this.attackInterval = 0;
        this.currentCooldownTicks = 0;
    }

    @Override
    public void tick() {
        if (this.attackInterval > 0) this.attackInterval--;
        if (this.currentCooldownTicks > 0) this.currentCooldownTicks--;
        super.tick();
        LivingEntity target = this.mob.getTarget();
        if (target != null) {
            double dx = target.getX() - this.mob.getX();
            double dz = target.getZ() - this.mob.getZ();
            double dy = Math.abs(target.getY() - this.mob.getY());
            if (dx * dx + dz * dz <= this.getStopDistanceSqr(target) && dy <= 1.5) {
                this.mob.getNavigation().stop();
            }
        }
    }

    // 1.20.1 still hands the squared distance in, unlike 26.1 where MeleeAttackGoal dropped the
    // parameter and the goal recomputes it. Vanilla's value is used as given.
    @Override
    protected void checkAndPerformAttack(@NotNull LivingEntity enemy, double distSqr) {
        if (distSqr <= this.getAttackReachSqr(enemy)
                && this.attackInterval <= 0
                && this.currentCooldownTicks <= 0
                && this.attackCondition.test(enemy)) {
            this.attackInterval = this.adjustedTickDelay(20);
            this.resetAttackCooldown();
            this.currentCooldownTicks = this.attackCooldownTicks;
            this.mob.swing(InteractionHand.MAIN_HAND);
            this.onAttackAction.accept(enemy, this.animatable.animator());
        }
    }

    // 1.20.1 still declares getAttackReachSqr as protected on MeleeAttackGoal, so this stays an
    // override rather than the private method 26.1 turned it into once vanilla dropped it. Narrowing
    // it to private here is a compile error: a subclass cannot reduce an inherited method's access.
    /** Where to stop walking — {@link #stopDistance} when set, otherwise the strike range. */
    private double getStopDistanceSqr(@NotNull LivingEntity target) {
        if (this.stopDistance > 0) {
            return this.stopDistance * this.stopDistance;
        }
        return this.getAttackReachSqr(target);
    }

    @Override
    protected double getAttackReachSqr(@NotNull LivingEntity target) {
        if (this.attackReach > 0) {
            return this.attackReach * this.attackReach;
        }
        return this.mob.getBbWidth() * 2.0F * this.mob.getBbWidth() * 2.0F + target.getBbWidth();
    }
}
