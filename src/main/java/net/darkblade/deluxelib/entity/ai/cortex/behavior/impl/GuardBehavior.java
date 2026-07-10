package net.darkblade.deluxelib.entity.ai.cortex.behavior.impl;

import net.darkblade.deluxelib.entity.ai.cortex.StateEnum;
import net.darkblade.deluxelib.entity.ai.cortex.behavior.Behavior;
import net.darkblade.deluxelib.entity.ai.cortex.behavior.BehaviorContext;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import org.jetbrains.annotations.Nullable;

/**
 * Combat guard: tactical pause while attacks are on cooldown. Stands facing the target
 * and launches whatever the {@link AttackSelector} returns as soon as it is viable.
 *
 * <p>Losing the target is not handled here — use a global rule for "target lost → idle".</p>
 *
 * @param <E> entity type
 * @param <S> state enum type
 */
public class GuardBehavior<E extends Mob, S extends Enum<S> & StateEnum> implements Behavior<E, S> {

    @Nullable
    private final AttackSelector<? super E> attackSelector;

    private int chaseStateId = -1;
    private float chaseBeyondRange;

    /**
     * @param attackSelector picks the attack to launch, or {@code null} to only hold guard
     */
    public GuardBehavior(@Nullable AttackSelector<? super E> attackSelector) {
        this.attackSelector = attackSelector;
    }

    /**
     * Transitions back to {@code chaseState} when the target moves beyond {@code range}
     */
    public GuardBehavior<E, S> chase(StateEnum chaseState, float range) {
        this.chaseStateId = chaseState.id();
        this.chaseBeyondRange = range;
        return this;
    }

    @Override
    public void onEnter(E entity, BehaviorContext context) {
        entity.getNavigation().stop();
    }

    @Override
    public @Nullable Integer tick(E entity, BehaviorContext context) {
        final LivingEntity target = entity.getTarget();
        if (target == null) {
            return null;
        }

        entity.getLookControl().setLookAt(target);

        if (attackSelector != null) {
            final StateEnum attack = attackSelector.select(entity, context);
            if (attack != null) {
                return attack.id();
            }
        }

        // Target is escaping: resume the chase
        if (chaseStateId >= 0 && entity.distanceTo(target) > chaseBeyondRange) {
            return chaseStateId;
        }

        return null;
    }

}
