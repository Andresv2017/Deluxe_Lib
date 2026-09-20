package net.darkblade.deluxelib.entity.ai.cortex;

import org.jetbrains.annotations.Nullable;

/**
 * Condición que se evalúa cada tick por delante de la rutina activa, valga el estado que valga.
 *
 * <p>Es el sitio de las reglas que si no habría que repetir en cada rutina: "sin objetivo vivo,
 * al idle", "por debajo del 20% de vida, huir". Se evalúan en orden de registro y el primero que
 * devuelve un estado gana, encolando una transición interrumpida.</p>
 *
 * @param <E> tipo de la entidad
 * @param <S> enum de estados
 */
@FunctionalInterface
public interface Reflex<E, S extends Enum<S> & CortexState> {

    /**
     * @param activeState estado activo ahora mismo
     * @return estado al que saltar, o {@code null} para no hacer nada
     */
    @Nullable
    S check(E entity, Blackboard bb, S activeState);

}
