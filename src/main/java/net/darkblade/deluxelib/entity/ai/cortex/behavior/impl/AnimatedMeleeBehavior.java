package net.darkblade.deluxelib.entity.ai.cortex.behavior.impl;

import net.darkblade.deluxelib.anim.IAnimateable;
import net.darkblade.deluxelib.entity.ai.cortex.StateEnum;
import net.darkblade.deluxelib.entity.ai.cortex.behavior.Behavior;
import net.darkblade.deluxelib.entity.ai.cortex.behavior.BehaviorContext;
import net.darkblade.deluxelib.entity.ai.cortex.behavior.BehaviorData;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import org.jetbrains.annotations.Nullable;

/**
 * Generic animated melee attack state.
 *
 * <p>Damage does NOT live here: it is applied by the
 * {@link net.darkblade.deluxelib.combat.HitWindow} bound to the animation. This behavior
 * only governs the timing of the state, facing during the anticipation phase, optional
 * combo chaining, and the shared attack cooldown.</p>
 *
 * <p>By default a started swing is committed (super armor): it cannot be interrupted.
 * Opt out with {@link #interruptible()}.</p>
 *
 * <pre>{@code
 * new AnimatedMeleeBehavior<>("attack_slash", 15, MyState.COMBAT_IDLE)
 *         .faceTargetUntil(6)
 *         .combo(MyState.ATTACK_SLASH_2, 0.75F, MELEE_RANGE + 0.5F)
 *         .cooldown(NEXT_MELEE_TIME, MELEE_COOLDOWN)
 * }</pre>
 *
 * @param <E> entity type
 * @param <S> state enum type
 */
public class AnimatedMeleeBehavior<E extends Mob & IAnimateable<E>, S extends Enum<S> & StateEnum> implements Behavior<E, S> {

    private final String animationName;
    private final int durationTicks;
    private final int recoveryStateId;

    /** Up to this tick the entity keeps turning towards the target (anticipation);
     * after it, the swing is committed in that direction. */
    private int faceTargetUntilTick;

    private int comboFollowupId = -1;
    private float comboChance;
    private float comboRange;

    @Nullable
    private BehaviorData<Long> cooldownKey;
    private int cooldownTicks;

    private boolean interruptible;

    /**
     * @param animationName one-shot attack animation played on enter
     * @param durationTicks total length of the attack state
     * @param recoveryState state to return to when the swing ends (usually a combat guard)
     */
    public AnimatedMeleeBehavior(String animationName, int durationTicks, StateEnum recoveryState) {
        this.animationName = animationName;
        this.durationTicks = durationTicks;
        this.recoveryStateId = recoveryState.id();
    }

    /**
     * Tracks the target during the anticipation phase, up to (and including) this tick
     */
    public AnimatedMeleeBehavior<E, S> faceTargetUntil(int tick) {
        this.faceTargetUntilTick = tick;
        return this;
    }

    /**
     * Chains into a follow-up attack state when the swing ends, skipping the recovery
     * state, if the target is still within {@code range} and the roll passes.
     */
    public AnimatedMeleeBehavior<E, S> combo(StateEnum followup, float chance, float range) {
        this.comboFollowupId = followup.id();
        this.comboChance = chance;
        this.comboRange = range;
        return this;
    }

    /**
     * Stores {@code gameTime + ticks} under {@code key} on exit (whether the attack
     * chained or not), so the {@link AttackSelector} can gate the next attack.
     */
    public AnimatedMeleeBehavior<E, S> cooldown(BehaviorData<Long> key, int ticks) {
        this.cooldownKey = key;
        this.cooldownTicks = ticks;
        return this;
    }

    /**
     * Allows the swing to be interrupted (default: committed / super armor)
     */
    public AnimatedMeleeBehavior<E, S> interruptible() {
        this.interruptible = true;
        return this;
    }

    @Override
    public void onEnter(E entity, BehaviorContext context) {
        entity.getNavigation().stop();
        entity.getAnimator().play(entity.getAnimator().getByName(animationName));
    }

    @Override
    public @Nullable Integer tick(E entity, BehaviorContext context) {
        final LivingEntity target = entity.getTarget();

        if (target != null && context.ticksInState() <= faceTargetUntilTick) {
            entity.getLookControl().setLookAt(target);
        }

        if (context.ticksInState() < durationTicks) {
            return null;
        }

        // Combo chaining: goes straight into the next swing without returning to guard
        if (comboFollowupId >= 0 && target != null
                && entity.distanceTo(target) <= comboRange
                && entity.getRandom().nextFloat() < comboChance) {
            return comboFollowupId;
        }

        return recoveryStateId;
    }

    @Override
    public boolean canBeInterrupted(E entity, BehaviorContext context, int interruptingStateId) {
        return interruptible;
    }

    @Override
    public void onExit(E entity, BehaviorContext context, boolean interrupted) {
        if (interrupted) {
            entity.getAnimator().stop(entity.getAnimator().getByName(animationName));
        }

        if (cooldownKey != null) {
            context.set(cooldownKey, entity.level().getGameTime() + cooldownTicks);
        }
    }

}
