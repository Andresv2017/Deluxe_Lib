package net.darkblade.deluxelib.item;

import net.darkblade.deluxelib.entity.projectile.ThrownWeapon;
import org.jetbrains.annotations.NotNull;
import net.minecraft.core.Direction;
import net.minecraft.core.Position;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import net.minecraft.core.dispenser.AbstractProjectileDispenseBehavior;
import net.minecraft.core.dispenser.DispenseItemBehavior;
import net.minecraft.world.level.Level;

/**
 * A melee weapon you can also throw: hold right-click to charge, release to launch a
 * {@link ThrownWeapon}, mirroring the trident's charge-and-release. No riptide dash.
 *
 * <p>Everything here is the throw <em>mechanism</em>. What the weapon is like — its damage, attack
 * speed and reach — is not: build those with {@code Item.Properties.attributes(...)} at registration,
 * the same way {@code TridentItem} does. Deliberately kept out of this class, since two weapons
 * sharing a throw are not thereby the same weapon.
 *
 * <p>Subclasses supply the two ways a projectile can come into existence — thrown by a living entity,
 * or dispensed at a position — and may retune the four throw parameters below.
 */
public abstract class ThrownWeaponItem extends Item {

    protected ThrownWeaponItem(Item.Properties properties) {
        super(properties);
    }

    /** Builds the in-flight entity for a throw by {@code owner}. */
    protected abstract ThrownWeapon createThrown(Level level, LivingEntity owner, ItemStack pickupItemStack);

    /** Builds the in-flight entity for a dispenser shot, which has no owner. */
    protected abstract ThrownWeapon createDispensed(Level level, Position position, ItemStack pickupItemStack);

    /** Minimum charge, in ticks, before releasing actually throws. Below it, nothing happens. */
    protected int throwThresholdTicks() {
        return 10;
    }

    protected float throwVelocity() {
        return 2.5F;
    }

    protected float throwInaccuracy() {
        return 1.0F;
    }

    protected SoundEvent throwSound() {
        return SoundEvents.TRIDENT_THROW;
    }

    @Override
    public UseAnim getUseAnimation(ItemStack itemStack) {
        return UseAnim.SPEAR;   // 1.20.1 calls the trident's hold pose SPEAR
    }

    @Override
    public int getUseDuration(ItemStack itemStack) {
        return 72000;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack held = player.getItemInHand(hand);
        player.startUsingItem(hand);
        return InteractionResultHolder.consume(held);
    }

    /**
     * Launches the weapon when the charge is released.
     *
     * <p>Rebuilt for 1.20.1, which predates every helper 26.1 leans on here: {@code releaseUsing}
     * returns {@code void} rather than a boolean, {@code ItemStack#consumeAndReturn} and
     * {@code Projectile#spawnProjectileFromRotation} do not exist, {@code hasInfiniteMaterials} is
     * {@code Abilities#instabuild}, and {@code Level#playSound} takes coordinates rather than an
     * entity. The sequence is the same one {@code TridentItem} follows on this version: build the
     * projectile, aim it from the shooter's rotation, add it, then consume the stack.
     */
    @Override
    public void releaseUsing(@NotNull ItemStack itemStack, @NotNull Level level, @NotNull LivingEntity entity,
                             int remainingTime) {
        if (!(entity instanceof Player player)) {
            return;
        }
        int timeHeld = this.getUseDuration(itemStack) - remainingTime;
        if (timeHeld < this.throwThresholdTicks()) {
            return;
        }
        if (level.isClientSide) {
            return;
        }
        player.awardStat(Stats.ITEM_USED.get(this));

        boolean creative = player.getAbilities().instabuild;
        ThrownWeapon thrown = this.createThrown(level, player, itemStack.copy());
        thrown.shootFromRotation(player, player.getXRot(), player.getYRot(), 0.0F,
                this.throwVelocity(), this.throwInaccuracy());
        thrown.pickup = creative ? AbstractArrow.Pickup.CREATIVE_ONLY : AbstractArrow.Pickup.ALLOWED;
        level.addFreshEntity(thrown);
        level.playSound(null, thrown.getX(), thrown.getY(), thrown.getZ(), this.throwSound(),
                SoundSource.PLAYERS, 1.0F, 1.0F);

        if (!creative) {
            itemStack.shrink(1);
        }
    }

    /**
     * Dispenser behaviour for this weapon. Register it once, e.g. in {@code FMLCommonSetupEvent}:
     * {@code DispenserBlock.registerBehavior(MY_SPEAR.get(), MY_SPEAR.get().dispenseBehavior())}.
     *
     * <p>26.1 gets this for free by implementing {@code ProjectileItem}, an interface added in
     * 1.20.5 that lets an item declare how it becomes a projectile. 1.20.1 predates it: the
     * dispenser path is a {@link DispenseItemBehavior} registered against the item, so the same
     * {@link #createDispensed} contract is exposed through one here instead. Nothing about the
     * projectile itself changes.
     */
    public DispenseItemBehavior dispenseBehavior() {
        return new AbstractProjectileDispenseBehavior() {
            @Override
            protected Projectile getProjectile(Level level, Position position, ItemStack stack) {
                ThrownWeapon thrown = ThrownWeaponItem.this.createDispensed(level, position, stack.copyWithCount(1));
                thrown.pickup = AbstractArrow.Pickup.ALLOWED;
                return thrown;
            }
        };
    }
}
