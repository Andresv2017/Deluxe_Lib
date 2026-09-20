package net.darkblade.deluxelib.entity;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

/**
 * Marks a capability interface whose implementors are required to also be a {@link LivingEntity},
 * and centralizes the cast that requirement implies.
 *
 * <p>Several of this library's capabilities need it — {@code Possessable} and {@code Perchable} today
 * — always for the same reason: their machinery has to <em>find</em> candidates by scanning an area,
 * and {@code level.getEntitiesOfClass(LivingEntity.class, …)} only stays cheap if the contract
 * guarantees the narrower type. Widening to {@link Entity} would mean scanning every entity in the
 * box — item frames, dropped items, projectiles — instead of just the living ones.
 *
 * <p><b>Why this is its own interface rather than the same default repeated.</b> Java forbids a class
 * from inheriting two unrelated {@code default} methods with the same signature: it must override to
 * disambiguate. So when both capabilities declared their own {@code asEntity()}, every entity that
 * was both possessable and perchable was forced to write a pointless override picking between two
 * identical implementations. Hoisting the default into one shared supertype makes it a single
 * inherited method again, and the problem cannot recur for capabilities added later.
 *
 * <p>Purely additive: extending this changes nothing an existing implementor sees.
 */
public interface LivingEntityBacked {

    /** This capability's holder as the living entity it is required to be. */
    default LivingEntity asEntity() {
        return (LivingEntity) this;
    }
}
