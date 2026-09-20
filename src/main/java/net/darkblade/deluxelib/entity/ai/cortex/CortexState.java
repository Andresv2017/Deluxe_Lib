package net.darkblade.deluxelib.entity.ai.cortex;

/**
 * Contrato de los enums de estado que conduce un {@link Cortex}.
 *
 * <p>El id entero existe por una sola razón: viajar por red. El FSM en sí trabaja siempre con la
 * constante del enum, nunca con el id, así que este número solo tiene que ser estable entre
 * cliente y servidor — no tiene que ser denso, ni empezar en cero, ni coincidir con el ordinal.</p>
 */
public interface CortexState {

    /** Id estable para sincronización de red. Único dentro de su enum. */
    int id();

    /** Provisto por el propio enum. */
    String name();

}
