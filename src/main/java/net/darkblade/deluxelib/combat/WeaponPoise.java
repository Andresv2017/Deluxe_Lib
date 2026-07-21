package net.darkblade.deluxelib.combat;

import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.DiggerItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.TridentItem;

/**
 * Elden-Ring-style poise damage: how much a single hit drains a {@link Staggerable}'s poise pool,
 * decided by the <em>attack</em> (weapon type + how committed the swing was), <b>not</b> by the HP
 * damage dealt. This is the deliberate departure from a damage-proportional model — a slow axe
 * breaks a stance far faster than a fast dagger of equal damage, and mob armor no longer doubles as
 * stagger resistance (poise is computed pre-mitigation, in {@code LivingHurtEvent}).
 *
 * <p>Two modifiers stack on the base:
 * <ul>
 *   <li><b>Weapon class</b> — ranged &lt; sword &lt; trident &lt; axe (see the constants).</li>
 *   <li><b>Attack commitment</b> — a player's melee swing is scaled by its attack-strength charge
 *       ({@code getAttackStrengthScale}), so a fully-wound blow breaks much more than a spam-click.
 *       Vanilla Minecraft's attack cooldown stands in for Elden Ring's charged R2.</li>
 * </ul>
 *
 * <p>A {@link HitWindow} that staged an explicit {@link HitWindow#poiseDamage} value (mob-vs-mob
 * stance breaks) overrides all of this — see {@link #forHit}.
 */
public final class WeaponPoise {

    /** Base poise per fully-committed melee hit, by weapon class. Tuned against {@code maxPoise} ~20
     * (axe ≈ 3 hits, sword ≈ 5, ranged ≈ 7). */
    public static final float UNARMED = 2.0F;   // fists / generic living attacker
    public static final float TOOL    = 3.0F;   // pickaxe / shovel / hoe
    public static final float RANGED  = 3.0F;   // arrow / crossbow bolt / thrown
    public static final float SWORD   = 4.0F;
    public static final float TRIDENT = 5.0F;
    public static final float AXE     = 7.0F;   // the stance-breaker

    /** Poise multiplier of a fully-charged vs. an uncharged melee swing: charge 0 → 25%, charge 1 →
     * 100%. Keeps spam-clicking from doing zero poise while still rewarding timed, committed hits. */
    private static final float MIN_CHARGE_SCALE = 0.25F;

    private WeaponPoise() {}

    /**
     * Poise damage for one hit on {@code target}, before the guard-block reduction. An explicit
     * staged value (from a {@link HitWindow}) wins; otherwise it's {@code weaponBase × chargeScale}.
     * Returns 0 for environmental damage (no attacker, not a projectile) so fire/fall/etc. never
     * drain poise. Consumes any staged value as a side effect (exactly one path fires per hit).
     */
    public static float forHit(DamageSource source, Staggerable target) {
        float staged = target.poise().consumeStagedPoise();
        if (staged >= 0.0F) {
            return staged;
        }
        return baseFor(source) * chargeMultiplier(source);
    }

    /** Base weapon poise for a damage source, before charge scaling. 0 = no poise (environmental). */
    public static float baseFor(DamageSource source) {
        if (isProjectile(source)) {
            return RANGED;
        }
        Entity attacker = source.getEntity();
        if (attacker instanceof LivingEntity living) {
            Item item = living.getMainHandItem().getItem();
            // AxeItem extends DiggerItem, so it must be tested before the DiggerItem catch-all.
            if (item instanceof AxeItem)     return AXE;
            if (item instanceof TridentItem) return TRIDENT;
            if (item instanceof SwordItem)   return SWORD;
            if (item instanceof DiggerItem)  return TOOL;
            return UNARMED;
        }
        return 0.0F; // no living attacker and not a projectile → environmental, no poise
    }

    /** Melee commitment scale (0.25..1.0) from the player's attack charge; 1.0 for mobs and ranged. */
    public static float chargeMultiplier(DamageSource source) {
        if (isProjectile(source)) {
            return 1.0F; // ranged base is already low; draw strength could scale it later
        }
        if (source.getEntity() instanceof Player player) {
            float scale = Mth.clamp(player.getAttackStrengthScale(0.5F), 0.0F, 1.0F);
            return Mth.lerp(scale, MIN_CHARGE_SCALE, 1.0F);
        }
        return 1.0F; // non-player melee (mobs) always land a full-commitment hit
    }

    private static boolean isProjectile(DamageSource source) {
        return source.is(DamageTypeTags.IS_PROJECTILE) || source.getDirectEntity() instanceof Projectile;
    }
}
