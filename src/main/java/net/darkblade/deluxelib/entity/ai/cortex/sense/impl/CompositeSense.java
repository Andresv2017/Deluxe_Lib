package net.darkblade.deluxelib.entity.ai.cortex.sense.impl;

import net.darkblade.deluxelib.entity.ai.cortex.sense.Sense;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Stacks several {@link Sense} instances.
 *
 * Place the highest priority sense at the end of the list.
 *
 * @param <E> the host entity type
 */
public class CompositeSense<E extends LivingEntity> implements Sense<E> {

    private final List<Sense<? super E>> members;

    @SafeVarargs
    public CompositeSense(Sense<? super E>... members) {
        this.members = List.of(members);
    }

    public CompositeSense(List<Sense<? super E>> members) {
        this.members = List.copyOf(members);
    }

    @Override
    public void attach(E entity) {
        for (final Sense<? super E> member : members) {
            member.attach(entity);
        }

    }

    @Override
    public void update(E entity) {
        for (final Sense<? super E> member : members) {
            member.update(entity);
        }

    }

    @Override
    public void detach(E entity) {
        for (final Sense<? super E> member : members) {
            member.detach(entity);
        }

    }

    @Override
    public void onDamaged(E entity, @Nullable DamageSource source, float amount) {
        for (final Sense<? super E> member : members) {
            member.onDamaged(entity, source, amount);
        }

    }

}
