package net.darkblade.deluxelib.entity.ai.cortex.behavior.impl;

import net.darkblade.deluxelib.entity.ai.cortex.StateEnum;
import net.darkblade.deluxelib.entity.ai.cortex.behavior.Behavior;
import net.darkblade.deluxelib.entity.ai.cortex.behavior.BehaviorContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.pathfinder.Path;
import org.jetbrains.annotations.Nullable;

/**
 * Active pursuit: runs towards the target and, as soon as the {@link AttackSelector}
 * deems an attack viable, transitions into it.
 *
 * <p>Losing the target is not handled here — use a global rule for "target lost → idle"
 * so the check isn't duplicated across states.</p>
 *
 * @param <E> entity type
 * @param <S> state enum type
 */
public class ChaseTargetBehavior<E extends Mob, S extends Enum<S> & StateEnum> implements Behavior<E, S> {

    private final double speed;
    @Nullable
    private final AttackSelector<? super E> attackSelector;

    private int repathInterval = 10;
    private int guardStateId = -1;
    private float guardRange;

    /**
     * @param speed          navigation speed modifier
     * @param attackSelector picks the attack to launch, or {@code null} to only chase
     */
    public ChaseTargetBehavior(double speed, @Nullable AttackSelector<? super E> attackSelector) {
        this.speed = speed;
        this.attackSelector = attackSelector;
    }

    /**
     * Transitions to {@code guardState} when the target is within {@code range} but no
     * attack is viable (cooldowns), instead of hugging the target.
     */
    public ChaseTargetBehavior<E, S> guard(StateEnum guardState, float range) {
        this.guardStateId = guardState.id();
        this.guardRange = range;
        return this;
    }

    /**
     * How often (in ticks) the path to the target is recomputed. Default: 10.
     */
    public ChaseTargetBehavior<E, S> repathEvery(int ticks) {
        this.repathInterval = ticks;
        return this;
    }

    @Override
    public @Nullable Integer tick(E entity, BehaviorContext context) {
        final LivingEntity target = entity.getTarget();
        if (target == null) {
            return null;
        }

        entity.getLookControl().setLookAt(target);

        // Staleness-gated repath: recompute only when the current path no longer leads to the
        // target (finished, missing, or the target strayed from its endpoint). A blind
        // fixed-interval repath regenerates the path from the mob's current block every time,
        // and the fresh first node's bearing jitters with block rounding — with a steering
        // controller that was a periodic course-correction kick; the carrot steer point (see
        // DirectionalMoveControl) absorbs most of it, but not recomputing at all is still better.
        if (context.ticksInState() % repathInterval == 0 && isPathStale(entity, target)) {
            entity.getNavigation().moveTo(target, speed);
        }

        if (attackSelector != null) {
            final StateEnum attack = attackSelector.select(entity, context);
            if (attack != null) {
                return attack.id();
            }
        }

        // In range but attacks are on cooldown: tactical guard
        if (guardStateId >= 0 && entity.distanceTo(target) <= guardRange) {
            return guardStateId;
        }

        return null;
    }

    /** True when the current path no longer represents a route to the target: navigation idle,
     *  no path at all, or the target has moved more than ~1.5 blocks from the path's goal. */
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
    public void onExit(E entity, BehaviorContext context, boolean interrupted) {
        entity.getNavigation().stop();
    }

}
