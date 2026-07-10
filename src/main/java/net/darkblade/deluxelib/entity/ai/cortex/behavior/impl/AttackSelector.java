package net.darkblade.deluxelib.entity.ai.cortex.behavior.impl;

import net.darkblade.deluxelib.entity.ai.cortex.StateEnum;
import net.darkblade.deluxelib.entity.ai.cortex.behavior.BehaviorContext;
import org.jetbrains.annotations.Nullable;

/**
 * Decides which attack state (if any) the entity should transition into right now.
 *
 * <p>This is the per-mob "combat brain": it owns the ranges, cooldowns and weights of the
 * attack repertoire. Library behaviors like {@link ChaseTargetBehavior} and
 * {@link GuardBehavior} query it every tick and transition to whatever it returns.</p>
 *
 * @param <E> entity type
 */
@FunctionalInterface
public interface AttackSelector<E> {

    /**
     * Returns the state to transition into, or {@code null} if no attack is viable
     * (out of range, on cooldown, etc.) and the current behavior should continue.
     */
    @Nullable
    StateEnum select(E entity, BehaviorContext context);

}
