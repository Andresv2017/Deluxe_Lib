package net.darkblade.deluxelib.entity.ai.cortex.routine;

import net.darkblade.deluxelib.entity.ai.cortex.Blackboard;
import net.darkblade.deluxelib.entity.ai.cortex.CortexState;
import org.jetbrains.annotations.Nullable;

/**
 * Decide qué ataque lanzar ahora mismo, si es que alguno.
 *
 * <p>Es el repertorio de combate de cada mob: rangos, cooldowns y pesos viven aquí, no en las
 * rutinas de la librería. {@link net.darkblade.deluxelib.entity.ai.cortex.routine.impl.PursueRoutine}
 * y {@link net.darkblade.deluxelib.entity.ai.cortex.routine.impl.PoiseRoutine} lo consultan cada
 * tick y saltan a lo que devuelva.</p>
 *
 * @param <E> tipo de la entidad
 * @param <S> enum de estados
 */
@FunctionalInterface
public interface StrikePicker<E, S extends Enum<S> & CortexState> {

    /**
     * @return estado de ataque al que entrar, o {@code null} si ninguno es viable ahora
     *         (fuera de rango, en cooldown) y la rutina actual debe continuar
     */
    @Nullable
    S pick(E entity, Blackboard bb);

}
