package net.darkblade.deluxelib.entity.ai.cortex;

import net.darkblade.deluxelib.entity.ai.cortex.routine.Routine;
import net.darkblade.deluxelib.entity.ai.cortex.sense.Sense;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;

/**
 * Construye un {@link Cortex}. Se obtiene con {@link Cortex#builder(Enum)}.
 *
 * @param <E> tipo de la entidad
 * @param <S> enum de estados
 */
public class CortexBuilder<E, S extends Enum<S> & CortexState> {

    final S initialState;
    final EnumMap<S, Routine<E, S>> routines;
    final EnumMap<S, EnumSet<S>> denied;
    final List<Reflex<E, S>> reflexes = new ArrayList<>();

    @Nullable
    Sense<? super E> sense;

    CortexBuilder(S initialState) {
        this.initialState = initialState;
        final Class<S> type = initialState.getDeclaringClass();
        this.routines = new EnumMap<>(type);
        this.denied = new EnumMap<>(type);
    }

    /** Asocia una rutina a un estado. */
    public CortexBuilder<E, S> bind(S state, Routine<E, S> routine) {
        this.routines.put(state, routine);
        return this;
    }

    /** Prohíbe una transición concreta. Los intentos se ignoran en silencio. */
    public CortexBuilder<E, S> deny(S from, S to) {
        this.denied.computeIfAbsent(from, key -> EnumSet.noneOf(this.initialState.getDeclaringClass()))
                .add(to);
        return this;
    }

    /** Prohíbe varias transiciones desde el mismo estado. */
    @SafeVarargs
    public final CortexBuilder<E, S> denyAll(S from, S... to) {
        final EnumSet<S> set = this.denied.computeIfAbsent(
                from, key -> EnumSet.noneOf(this.initialState.getDeclaringClass()));
        for (final S state : to) {
            set.add(state);
        }

        return this;
    }

    /** Añade un reflejo, evaluado cada tick por delante de la rutina activa. */
    public CortexBuilder<E, S> reflex(Reflex<E, S> reflex) {
        this.reflexes.add(reflex);
        return this;
    }

    /** Instala el sistema de percepción. */
    public CortexBuilder<E, S> sense(@Nullable Sense<? super E> sense) {
        this.sense = sense;
        return this;
    }

    /**
     * @throws IllegalStateException si el estado inicial no tiene rutina asociada
     */
    public Cortex<E, S> build() {
        if (!this.routines.containsKey(this.initialState)) {
            throw new IllegalStateException(String.format(
                    "[DeluxeLib] El estado inicial '%s' no tiene rutina asociada",
                    this.initialState.name()));
        }

        return new Cortex<>(this);
    }

}
