package net.darkblade.deluxelib.entity.ai.cortex;

/**
 * Contract for state enums used by the {@link Cortex} system.
 *
 * Each constant must provide a stable integer id that uniquely identifies the state.
 */
public interface StateEnum {

    int id();
    String name();

}
