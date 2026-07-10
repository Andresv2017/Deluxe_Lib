package net.darkblade.deluxelib.entity.ai.automaton;

import net.darkblade.deluxelib.entity.ai.automaton.behavior.BehaviorContext;
import org.jetbrains.annotations.Nullable;

/**
 * A global transition rule evaluated every tick before the active behavior.
 *
 * <p>Use this for conditions that should apply regardless of the current state.
 * Writing the check once here replaces duplicating it in every behavior.</p>
 *
 * <p>Global rules are evaluated in registration order. The first one that returns
 * a non-null state id wins and triggers an interrupted transition.</p>
 *
 * @param <E> the entity in this context
 */
@FunctionalInterface
public interface GlobalRule<E> {

    /**
     * Evaluated every tick before the active behavior runs
     *
     * @param entity the entity
     * @param context current behavior context
     * @param currentStateId the active state id
     * @return target state id to interrupt into, or {@code null} to do nothing
     */
    @Nullable
    Integer evaluate(E entity, BehaviorContext context, int currentStateId);

}
