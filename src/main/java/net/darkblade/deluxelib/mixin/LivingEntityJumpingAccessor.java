package net.darkblade.deluxelib.mixin;

import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Reads {@code LivingEntity.jumping}, which is {@code protected} with no getter.
 *
 * <p>Needed by anything that flies a creature from a rider's keys. For a <em>passenger</em> the
 * server does know whether jump is held — vanilla sends {@code ServerboundPlayerInputPacket} only
 * while riding, and its handler calls {@code setJumping} — but nothing exposes the result, and the
 * field belongs to the rider rather than to the vehicle, so {@code protected} access does not reach
 * it from the vehicle's own code either.
 *
 * <p>26.1 needs no equivalent: there the whole input arrives as a record through
 * {@code ServerPlayer.getLastClientInput()}.
 */
@Mixin(LivingEntity.class)
public interface LivingEntityJumpingAccessor {

    @Accessor("jumping")
    boolean deluxelib$isJumping();
}
