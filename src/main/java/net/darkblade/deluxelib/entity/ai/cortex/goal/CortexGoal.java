package net.darkblade.deluxelib.entity.ai.cortex.goal;

import net.darkblade.deluxelib.entity.ai.cortex.Cortex;
import net.darkblade.deluxelib.entity.ai.cortex.StateEnum;
import net.minecraft.world.entity.ai.goal.Goal;

import java.util.EnumSet;

/**
 * Bridges a {@link Cortex} into vanilla's {@link Goal} system.
 *
 * @param <E> entity type
 * @param <S> state enum type
 */
public class CortexGoal<E, S extends Enum<S> & StateEnum> extends Goal {

    private final E entity;
    private final Cortex<E, S> cortex;

    public CortexGoal(E entity, Cortex<E, S> cortex) {
        this.entity = entity;
        this.cortex = cortex;
        this.setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        return true;
    }

    @Override
    public void start() {
        cortex.start(entity);
    }

    @Override
    public void stop() {
        cortex.stop(entity);
    }

    @Override
    public void tick() {
        cortex.tick(entity);
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

}
