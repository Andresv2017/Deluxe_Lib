package net.darkblade.deluxelib.entity.ai.cortex.routine;

import net.darkblade.deluxelib.entity.ai.cortex.Blackboard;
import net.darkblade.deluxelib.entity.ai.cortex.CortexState;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.Nullable;

/**
 * Lo que hace la entidad mientras un estado está activo.
 *
 * <p>Devolver un estado desde {@link #run} pide la transición; devolver {@code null} significa
 * "sigo en lo mío". Las transiciones son tipadas: solo puedes devolver un estado del enum de esta
 * entidad, no un id suelto.</p>
 *
 * <h4>Orden de llamadas</h4>
 * <ol>
 *   <li>{@link #enter} — una vez, al activarse</li>
 *   <li>{@link #run} — cada tick</li>
 *   <li>{@link #exit} — al salir</li>
 * </ol>
 *
 * <p>El resto son avisos de eventos, no parte del ciclo: {@link #onDeath}, {@link #onEffect},
 * {@link #onTargetSwap} y {@link #onDamaged}.</p>
 *
 * @param <E> tipo de la entidad
 * @param <S> enum de estados
 */
@FunctionalInterface
public interface Routine<E, S extends Enum<S> & CortexState> {

    /** Cada tick. Devuelve el estado al que ir, o {@code null} para seguir aquí. */
    @Nullable
    S run(E entity, Blackboard bb);

    /** {@code false} da super armor: la interrupción hacia {@code incoming} se descarta. */
    default boolean allowsInterrupt(E entity, Blackboard bb, S incoming) {
        return true;
    }

    default void enter(E entity, Blackboard bb) {
    }

    default void exit(E entity, Blackboard bb, boolean interrupted) {
    }

    default void onDeath(E entity, Blackboard bb) {
    }

    default void onEffect(E entity, Blackboard bb, @Nullable MobEffectInstance effect) {
    }

    default void onTargetSwap(E entity, Blackboard bb, @Nullable LivingEntity previous, @Nullable LivingEntity current) {
    }

    /** Reacción a daño. Devuelve un estado para pedir una transición interrumpida. */
    @Nullable
    default S onDamaged(E entity, Blackboard bb, float amount) {
        return null;
    }

}
