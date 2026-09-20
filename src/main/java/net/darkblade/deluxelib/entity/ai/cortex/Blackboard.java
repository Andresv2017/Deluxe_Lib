package net.darkblade.deluxelib.entity.ai.cortex;

import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;

import java.util.Map;

/**
 * Pizarra por entidad: el sitio donde las rutinas dejan lo que la siguiente necesita saber.
 *
 * <p>Un solo almacén, y lo que se guarda sobrevive a los cambios de estado — cooldowns, contadores
 * de combo, cualquier cosa que mida tiempo entre estados. Lo que solo vale dentro de un estado no
 * necesita pizarra: cabe en un campo de la propia rutina.</p>
 */
public class Blackboard {

    private final Map<String, Object> values = new Object2ObjectOpenHashMap<>();

    private int stateAge;
    private int priorStateId = -1;
    private boolean interrupted;

    /** El valor guardado, o el valor por defecto de la clave si no hay nada. */
    @SuppressWarnings("unchecked")
    public <T> T get(BlackboardKey<T> key) {
        return (T) this.values.getOrDefault(key.key(), key.defaultValue());
    }

    public <T> void put(BlackboardKey<T> key, T value) {
        this.values.put(key.key(), value);
    }

    /** Suma sobre una clave entera. */
    public void bump(BlackboardKey<Integer> key, int amount) {
        put(key, get(key) + amount);
    }

    /** Borra la clave. */
    public void drop(BlackboardKey<?> key) {
        this.values.remove(key.key());
    }

    /** Vacía la pizarra entera. */
    public void wipe() {
        this.values.clear();
    }

    /** Ticks que lleva activo el estado actual. */
    public int stateAge() {
        return this.stateAge;
    }

    /** Id del estado del que se viene, o -1 si es el primero. */
    public int priorStateId() {
        return this.priorStateId;
    }

    /** True si se entró a este estado por una interrupción. */
    public boolean interrupted() {
        return this.interrupted;
    }

    // Escritos solo por Cortex. Package-private a propósito: no son parte de la API pública.

    void setStateAge(int stateAge) {
        this.stateAge = stateAge;
    }

    void setPriorState(int priorStateId) {
        this.priorStateId = priorStateId;
    }

    void setInterrupted(boolean interrupted) {
        this.interrupted = interrupted;
    }

}
