package net.darkblade.deluxelib.entity.projectile;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * A thrown melee weapon in flight — a spear, javelin, throwing axe. Behaves as a heavy, high-damage
 * arrow: {@link AbstractArrow} already handles flight physics, sticking into blocks, piercing and
 * pickup, so none of that is reimplemented here. Unlike vanilla's trident there is no
 * loyalty/riptide return; once thrown it flies straight and sticks, not like a boomerang.
 *
 * <p><b>The one behaviour this class exists for is {@link #onHitEntity}.</b> {@code AbstractArrow}
 * discards the projectile after a successful hit, which is right for an arrow (nobody expects to pull
 * one back out of a mob) and wrong for a thrown weapon: yours should bleed off its speed and drop to
 * the ground nearby so it can be picked up again. Everything else on this class is the small amount
 * of configuration that behaviour needs.
 *
 * <p><b>Why damage is a method and not a field:</b> {@code AbstractArrow.baseDamage} is {@code private}
 * with no subclass access, so a thrown weapon cannot feed its damage through the arrow machinery at
 * all — it has to apply its own in {@code onHitEntity}. Vanilla's {@code ThrownTrident} does exactly
 * the same thing for the same reason.
 *
 * <p>Subclasses must still supply {@code getPickupItem()} (inherited from
 * {@link AbstractArrow}) — the item you get back when you pick it up. {@code
 * getDefaultHitGroundSoundEvent()} is deliberately <em>not</em> overridden here: which thud a weapon
 * makes is per-weapon flavour, not mechanism.
 */
public abstract class ThrownWeapon extends AbstractArrow {

    /** Used by {@code EntityType.Builder.of(...)} and on the client for incoming spawn packets. */
    protected ThrownWeapon(EntityType<? extends ThrownWeapon> type, Level level) {
        super(type, level);
    }

    /** Thrown by a player or mob, typically from a {@code ThrownWeaponItem}. */
    protected ThrownWeapon(EntityType<? extends ThrownWeapon> type, Level level, LivingEntity owner,
                           ItemStack pickupItemStack) {
        // 1.20.1's AbstractArrow takes no pickup stack: it comes from the abstract getPickupItem().
        super(type, owner, level);
    }

    /** Spawned at a fixed position with no owner — e.g. from a dispenser via {@code ProjectileItem}. */
    protected ThrownWeapon(EntityType<? extends ThrownWeapon> type, Level level, double x, double y, double z,
                           ItemStack pickupItemStack) {
        // Same as above -- the 1.20.5 rework that threads the stack through the constructor is not here.
        super(type, x, y, z, level);
    }

    /**
     * Mirror of vanilla's own {@code knockback}, which is private on 1.20.1's {@link AbstractArrow}
     * and is applied inside the {@code onHitEntity} this class replaces. Overriding the setter keeps
     * the vanilla API working for callers while making the value readable here.
     */
    private int knockbackStrength;

    @Override
    public void setKnockback(int knockback) {
        super.setKnockback(knockback);
        this.knockbackStrength = knockback;
    }

    /**
     * Whether the weapon in flight draws the enchantment foil, mirroring {@code ThrownTrident#isFoil()}.
     *
     * <p>26.1 reads this off {@code getPickupItemStackOrigin()}, the stack its {@link AbstractArrow}
     * keeps from the throw. 1.20.1's does not keep one -- the pickup stack comes from the abstract
     * {@code getPickupItem()} instead -- so the renderer asks the entity, exactly as vanilla's
     * trident renderer does.
     */
    public boolean isFoil() {
        return this.getPickupItem().hasFoil();
    }

    /**
     * The weapon in flight, for whatever needs to know what hit it (the poise rules). 1.20.1's
     * {@link AbstractArrow} keeps {@code getPickupItem()} protected.
     */
    public ItemStack getWeaponStack() {
        return this.getPickupItem();
    }

    /** Damage dealt on a direct hit. See the class javadoc for why this isn't {@code baseDamage}. */
    protected abstract float thrownDamage();

    /** How much of its speed the weapon keeps after hitting something — the rest is what makes it
     * drop nearby instead of sailing on. Override for a heavier or bouncier feel. */
    protected float speedRetentionOnHit() {
        return 0.2F;
    }

    @Override
    protected void onHitEntity(EntityHitResult hitResult) {
        Entity entity = hitResult.getEntity();
        Entity currentOwner = this.getOwner();
        DamageSource damageSource = this.damageSources().arrow(this, currentOwner != null ? currentOwner : this);
        if (entity.hurt(damageSource, this.thrownDamage())) {
            if (entity instanceof LivingEntity mob) {
                this.applyKnockback(mob);
                this.doPostHurtEffects(mob);
            }
            this.playSound(this.getHitGroundSoundEvent(), 1.0F, 1.0F);
        }
        // Deliberately no discard(), unlike a vanilla arrow: kill most of the speed and let gravity
        // plus AbstractArrow.tick()'s normal in-ground detection bring it to rest nearby for pickup.
        this.setDeltaMovement(this.getDeltaMovement().scale(this.speedRetentionOnHit()));
    }

    /**
     * Vanilla 1.20.1's arrow knockback, replicated because overriding {@code onHitEntity} skips the
     * copy that lives there. 26.1 calls {@code Projectile#doKnockback}, which does not exist here.
     *
     * <p>Computed from the current delta movement, before {@link #onHitEntity} bleeds the speed off,
     * so the push points along the direction of travel as vanilla intends.
     */
    private void applyKnockback(LivingEntity target) {
        if (this.knockbackStrength <= 0) {
            return;
        }
        double resistance = Math.max(0.0, 1.0 - target.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE));
        Vec3 push = this.getDeltaMovement()
                .multiply(1.0, 0.0, 1.0)
                .normalize()
                .scale(this.knockbackStrength * 0.6 * resistance);
        if (push.lengthSqr() > 0.0) {
            target.push(push.x, 0.1, push.z);
        }
    }
}
