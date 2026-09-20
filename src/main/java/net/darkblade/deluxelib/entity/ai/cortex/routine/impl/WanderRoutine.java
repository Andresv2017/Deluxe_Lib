package net.darkblade.deluxelib.entity.ai.cortex.routine.impl;

import net.darkblade.deluxelib.entity.ai.cortex.Blackboard;
import net.darkblade.deluxelib.entity.ai.cortex.CortexState;
import net.darkblade.deluxelib.entity.ai.cortex.routine.Routine;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Estado pasivo de ocio/patrulla. De vez en cuando pasea a una posición cercana al azar y, cuando
 * la percepción del cortex adquiere un objetivo, salta al estado configurado.
 *
 * <p>El {@code CortexGoal} monopoliza los flags MOVE/LOOK, así que el paseo se implementa aquí en
 * vez de con un {@code RandomStrollGoal} de vanilla aparte.</p>
 *
 * @param <E> tipo de la entidad
 * @param <S> enum de estados
 */
public class WanderRoutine<E extends PathfinderMob, S extends Enum<S> & CortexState> implements Routine<E, S> {

    private final double speed;

    @Nullable
    private S targetFoundState;
    private float wanderChance = 0.01F;
    private int horizontalRange = 10;
    private int verticalRange = 7;

    public WanderRoutine(double speed) {
        this.speed = speed;
    }

    /**
     * Salta a este estado en cuanto la entidad tiene un objetivo vivo (un rugido de alerta, o
     * directo al combate).
     */
    public WanderRoutine<E, S> onTargetFound(S state) {
        this.targetFoundState = state;
        return this;
    }

    /**
     * Probabilidad por tick de elegir un nuevo destino de paseo mientras está ociosa. Por
     * defecto: 0.01.
     */
    public WanderRoutine<E, S> wanderChance(float chance) {
        this.wanderChance = chance;
        return this;
    }

    /**
     * Radio de búsqueda del paseo. Por defecto: 10 horizontal, 7 vertical.
     */
    public WanderRoutine<E, S> wanderRange(int horizontal, int vertical) {
        this.horizontalRange = horizontal;
        this.verticalRange = vertical;
        return this;
    }

    @Override
    public @Nullable S run(E entity, Blackboard bb) {
        if (targetFoundState != null && entity.getTarget() != null && entity.getTarget().isAlive()) {
            return targetFoundState;
        }

        if (entity.getNavigation().isDone() && entity.getRandom().nextFloat() < wanderChance) {
            final Vec3 pos = DefaultRandomPos.getPos(entity, horizontalRange, verticalRange);
            if (pos != null) {
                entity.getNavigation().moveTo(pos.x, pos.y, pos.z, speed);
            }
        }

        return null;
    }

    @Override
    public void exit(E entity, Blackboard bb, boolean interrupted) {
        entity.getNavigation().stop();
    }

}
