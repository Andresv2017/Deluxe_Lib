package net.darkblade.deluxelib.entity.ai.cortex.sense;

import net.minecraft.world.damagesource.DamageSource;
import org.jetbrains.annotations.Nullable;

/**
 * Percepción enchufable: cómo esta entidad encuentra y conserva un objetivo, sin depender de los
 * target goals de vanilla.
 *
 * <p>Corre al principio de cada tick del cortex, antes de la rutina activa, de modo que la rutina
 * ya ve el objetivo actualizado.</p>
 *
 * @param <E> tipo de la entidad
 */
@FunctionalInterface
public interface Sense<E> {

    /** Una vez, al arrancar el cortex. */
    default void attach(E entity) {
    }

    /** Cada tick, antes de la rutina activa. */
    void update(E entity);

    /** Una vez, al parar el cortex. */
    default void detach(E entity) {
    }

    default void onDamaged(E entity, @Nullable DamageSource source, float amount) {
    }

}
