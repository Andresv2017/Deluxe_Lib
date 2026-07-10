package net.darkblade.deluxelib.entity.ai.cortex.behavior.impl;

import net.darkblade.deluxelib.anim.IAnimateable;
import net.darkblade.deluxelib.entity.ai.cortex.StateEnum;
import net.darkblade.deluxelib.entity.ai.cortex.behavior.Behavior;
import net.darkblade.deluxelib.entity.ai.cortex.behavior.BehaviorContext;
import net.minecraft.world.entity.Mob;
import org.jetbrains.annotations.Nullable;

/**
 * Plays a one-shot animation, waits a fixed number of ticks, then transitions.
 *
 * <p>Covers the common "cinematic state" pattern: alert roars, stuns, taunts,
 * celebrations, spawn intros. By default the state is uninterruptible and does not
 * track the target; opt in with {@link #faceTarget()} / {@link #interruptible()}.</p>
 *
 * <p>Subclass and override {@link #onEnter} (calling {@code super}) to add one-shot
 * side effects like knockback or particles.</p>
 *
 * @param <E> entity type
 * @param <S> state enum type
 */
public class TimedAnimationBehavior<E extends Mob & IAnimateable<E>, S extends Enum<S> & StateEnum> implements Behavior<E, S> {

    @Nullable
    private final String animationName;
    private final int durationTicks;
    private final int nextStateId;

    private boolean faceTarget;
    private boolean interruptible;

    /**
     * @param animationName one-shot animation played on enter, or {@code null} for a pure wait
     * @param durationTicks how long the state lasts
     * @param nextState     state to transition into when the time is up
     */
    public TimedAnimationBehavior(@Nullable String animationName, int durationTicks, StateEnum nextState) {
        this.animationName = animationName;
        this.durationTicks = durationTicks;
        this.nextStateId = nextState.id();
    }

    /**
     * Keeps the entity looking at its target for the whole duration
     */
    public TimedAnimationBehavior<E, S> faceTarget() {
        this.faceTarget = true;
        return this;
    }

    /**
     * Allows other states to interrupt this one (default: uninterruptible)
     */
    public TimedAnimationBehavior<E, S> interruptible() {
        this.interruptible = true;
        return this;
    }

    @Override
    public void onEnter(E entity, BehaviorContext context) {
        entity.getNavigation().stop();
        if (animationName != null) {
            entity.getAnimator().play(entity.getAnimator().getByName(animationName));
        }
    }

    @Override
    public @Nullable Integer tick(E entity, BehaviorContext context) {
        if (faceTarget && entity.getTarget() != null) {
            entity.getLookControl().setLookAt(entity.getTarget());
        }

        if (context.ticksInState() >= durationTicks) {
            return nextStateId;
        }

        return null;
    }

    @Override
    public boolean canBeInterrupted(E entity, BehaviorContext context, int interruptingStateId) {
        return interruptible;
    }

    @Override
    public void onExit(E entity, BehaviorContext context, boolean interrupted) {
        if (interrupted && animationName != null) {
            entity.getAnimator().stop(entity.getAnimator().getByName(animationName));
        }
    }

}
