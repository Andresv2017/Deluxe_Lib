package net.darkblade.deluxelib.entity.ai.cortex.behavior.impl;

import net.darkblade.deluxelib.entity.ai.cortex.StateEnum;
import net.darkblade.deluxelib.entity.ai.cortex.behavior.Behavior;
import net.darkblade.deluxelib.entity.ai.cortex.behavior.BehaviorContext;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Passive idle/patrol state. Occasionally strolls to a random nearby position and,
 * when the cortex's targeting acquires a target, transitions to the configured state.
 *
 * <p>The {@code CortexGoal} monopolizes the MOVE/LOOK flags, so wandering is
 * implemented here instead of with a separate vanilla {@code RandomStrollGoal}.</p>
 *
 * @param <E> entity type
 * @param <S> state enum type
 */
public class WanderBehavior<E extends PathfinderMob, S extends Enum<S> & StateEnum> implements Behavior<E, S> {

    private final double speed;

    private int targetFoundStateId = -1;
    private float wanderChance = 0.01F;
    private int horizontalRange = 10;
    private int verticalRange = 7;

    public WanderBehavior(double speed) {
        this.speed = speed;
    }

    /**
     * Transitions to this state as soon as the entity has a live target
     * (e.g. an alert roar or straight into combat)
     */
    public WanderBehavior<E, S> onTargetFound(StateEnum state) {
        this.targetFoundStateId = state.id();
        return this;
    }

    /**
     * Per-tick chance of picking a new stroll position while idle. Default: 0.01.
     */
    public WanderBehavior<E, S> wanderChance(float chance) {
        this.wanderChance = chance;
        return this;
    }

    /**
     * Stroll search radius. Default: 10 horizontal, 7 vertical.
     */
    public WanderBehavior<E, S> wanderRange(int horizontal, int vertical) {
        this.horizontalRange = horizontal;
        this.verticalRange = vertical;
        return this;
    }

    @Override
    public @Nullable Integer tick(E entity, BehaviorContext context) {
        if (targetFoundStateId >= 0 && entity.getTarget() != null && entity.getTarget().isAlive()) {
            return targetFoundStateId;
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
    public void onExit(E entity, BehaviorContext context, boolean interrupted) {
        entity.getNavigation().stop();
    }

}
