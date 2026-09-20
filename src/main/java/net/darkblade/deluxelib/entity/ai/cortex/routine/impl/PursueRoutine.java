package net.darkblade.deluxelib.entity.ai.cortex.routine.impl;

import net.darkblade.deluxelib.entity.ai.cortex.Blackboard;
import net.darkblade.deluxelib.entity.ai.cortex.CortexState;
import net.darkblade.deluxelib.entity.ai.cortex.routine.Routine;
import net.darkblade.deluxelib.entity.ai.cortex.routine.StrikePicker;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.pathfinder.Path;
import org.jetbrains.annotations.Nullable;

/**
 * Persecución activa: corre hacia el objetivo y, en cuanto el {@link StrikePicker} considera
 * viable un ataque, entra en él.
 *
 * <p>Perder el objetivo no se gestiona aquí — usa un reflejo para "sin objetivo → idle" y así no
 * repetir la comprobación en cada estado.</p>
 *
 * @param <E> tipo de la entidad
 * @param <S> enum de estados
 */
public class PursueRoutine<E extends Mob, S extends Enum<S> & CortexState> implements Routine<E, S> {

    private final double speed;

    @Nullable
    private final StrikePicker<? super E, S> strikePicker;

    private int repathInterval = 10;

    @Nullable
    private S guardState;
    private float guardRange;

    /**
     * @param speed        modificador de velocidad de navegación
     * @param strikePicker elige el ataque a lanzar, o {@code null} para solo perseguir
     */
    public PursueRoutine(double speed, @Nullable StrikePicker<? super E, S> strikePicker) {
        this.speed = speed;
        this.strikePicker = strikePicker;
    }

    /**
     * Salta a {@code guardState} cuando el objetivo está dentro de {@code range} pero ningún
     * ataque es viable (cooldowns), en vez de pegarse a él.
     */
    public PursueRoutine<E, S> guard(S guardState, float range) {
        this.guardState = guardState;
        this.guardRange = range;
        return this;
    }

    /**
     * Cada cuántos ticks se recalcula la ruta hacia el objetivo. Por defecto: 10.
     */
    public PursueRoutine<E, S> repathEvery(int ticks) {
        this.repathInterval = ticks;
        return this;
    }

    @Override
    public @Nullable S run(E entity, Blackboard bb) {
        final LivingEntity target = entity.getTarget();
        if (target == null) {
            return null;
        }

        entity.getLookControl().setLookAt(target);

        // Repath condicionado a que la ruta esté obsoleta: solo se recalcula cuando la actual ya no
        // lleva al objetivo (terminada, ausente, o el objetivo se alejó de su destino). Un repath
        // ciego a intervalo fijo regenera la ruta desde el bloque actual del mob cada vez, y el
        // rumbo del primer nodo nuevo tiembla con el redondeo a bloque — con un controlador de
        // steering eso era una patada de corrección periódica; el punto zanahoria (ver
        // DirectionalMoveControl) absorbe casi todo, pero no recalcular sigue siendo mejor.
        if (bb.stateAge() % repathInterval == 0 && isPathStale(entity, target)) {
            entity.getNavigation().moveTo(target, speed);
        }

        if (strikePicker != null) {
            final S attack = strikePicker.pick(entity, bb);
            if (attack != null) {
                return attack;
            }
        }

        // En rango pero con los ataques en cooldown: guardia táctica
        if (guardState != null && entity.distanceTo(target) <= guardRange) {
            return guardState;
        }

        return null;
    }

    /** True cuando la ruta actual ya no representa un camino al objetivo: navegación ociosa,
     *  sin ruta, o el objetivo se ha movido más de ~1.5 bloques del destino de la ruta. */
    private boolean isPathStale(E entity, LivingEntity target) {
        if (entity.getNavigation().isDone()) {
            return true;
        }

        Path path = entity.getNavigation().getPath();
        if (path == null) {
            return true;
        }

        BlockPos end = path.getTarget();
        return target.distanceToSqr(end.getX() + 0.5, end.getY(), end.getZ() + 0.5) > 1.5 * 1.5;
    }

    @Override
    public void exit(E entity, Blackboard bb, boolean interrupted) {
        entity.getNavigation().stop();
    }

}
