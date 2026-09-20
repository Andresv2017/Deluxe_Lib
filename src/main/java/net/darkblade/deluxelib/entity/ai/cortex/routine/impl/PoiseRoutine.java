package net.darkblade.deluxelib.entity.ai.cortex.routine.impl;

import net.darkblade.deluxelib.entity.ai.cortex.Blackboard;
import net.darkblade.deluxelib.entity.ai.cortex.CortexState;
import net.darkblade.deluxelib.entity.ai.cortex.routine.Routine;
import net.darkblade.deluxelib.entity.ai.cortex.routine.StrikePicker;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import org.jetbrains.annotations.Nullable;

/**
 * Guardia de combate: pausa táctica mientras los ataques están en cooldown. Se planta encarada al
 * objetivo y lanza lo que devuelva el {@link StrikePicker} en cuanto sea viable.
 *
 * <p>Perder el objetivo no se gestiona aquí — usa un reflejo para "sin objetivo → idle".</p>
 *
 * @param <E> tipo de la entidad
 * @param <S> enum de estados
 */
public class PoiseRoutine<E extends Mob, S extends Enum<S> & CortexState> implements Routine<E, S> {

    @Nullable
    private final StrikePicker<? super E, S> strikePicker;

    @Nullable
    private S chaseState;
    private float chaseBeyondRange;

    /**
     * @param strikePicker elige el ataque a lanzar, o {@code null} para solo aguantar la guardia
     */
    public PoiseRoutine(@Nullable StrikePicker<? super E, S> strikePicker) {
        this.strikePicker = strikePicker;
    }

    /**
     * Vuelve a {@code chaseState} cuando el objetivo se aleja más de {@code range}.
     */
    public PoiseRoutine<E, S> chase(S chaseState, float range) {
        this.chaseState = chaseState;
        this.chaseBeyondRange = range;
        return this;
    }

    @Override
    public void enter(E entity, Blackboard bb) {
        entity.getNavigation().stop();
    }

    @Override
    public @Nullable S run(E entity, Blackboard bb) {
        final LivingEntity target = entity.getTarget();
        if (target == null) {
            return null;
        }

        entity.getLookControl().setLookAt(target);

        if (strikePicker != null) {
            final S attack = strikePicker.pick(entity, bb);
            if (attack != null) {
                return attack;
            }
        }

        // El objetivo se escapa: retomar la persecución
        if (chaseState != null && entity.distanceTo(target) > chaseBeyondRange) {
            return chaseState;
        }

        return null;
    }

}
