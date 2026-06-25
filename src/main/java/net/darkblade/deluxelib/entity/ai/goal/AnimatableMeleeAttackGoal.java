package net.darkblade.deluxelib.entity.ai.goal;

import net.darkblade.deluxelib.anim.IAnimateable;
import net.darkblade.deluxelib.anim.MobAnimator;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import org.jetbrains.annotations.NotNull;

import java.util.function.BiConsumer;
import java.util.function.Predicate;


public class AnimatableMeleeAttackGoal extends MeleeAttackGoal {
    private final IAnimateable animable;

    private Predicate<LivingEntity> attackCondition = t -> true;
    private BiConsumer<LivingEntity, MobAnimator<?>> onAttackAction = (t, a) -> {};
    private int attackCooldownTicks = 0;

    private int attackInterval = 0;
    private int currentCooldownTicks = 0;
    private float attackReach = -1.0F;

    public AnimatableMeleeAttackGoal(@NotNull PathfinderMob mob, double speed, boolean followEvenIfNotSeen) {
        super(mob, speed, followEvenIfNotSeen);
        if (!(mob instanceof IAnimateable a)) {
            throw new IllegalArgumentException(mob.getClass().getName() + " must implement IAnimateable");
        }
        this.animable = a;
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
        // Stop navigation only when the mob is horizontally in reach AND on the same level —
        // using 3D distanceToSqr would halt navigation at the base of a ramp when the target
        // is above reach height but within the 3D sphere.
        LivingEntity target = this.mob.getTarget();
        if (target != null) {
            double dx = target.getX() - this.mob.getX();
            double dz = target.getZ() - this.mob.getZ();
            double dy = Math.abs(target.getY() - this.mob.getY());
            if (dx * dx + dz * dz <= this.getAttackReachSqr(target) && dy <= 1.5) {
                this.mob.getNavigation().stop();
            }
        }
    }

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
            this.onAttackAction.accept(enemy, this.animable.getAnimator());
        }
    }

    @Override
    protected double getAttackReachSqr(@NotNull LivingEntity target) {
        return this.attackReach > 0
                ? this.attackReach * this.attackReach
                : super.getAttackReachSqr(target);
    }
}
