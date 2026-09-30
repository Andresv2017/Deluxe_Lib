package net.darkblade.deluxelib.combat;

import net.darkblade.deluxelib.config.DeluxeServerConfig;
import net.darkblade.deluxelib.entity.projectile.ThrownWeapon;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.DiggerItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.level.ItemLike;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * How much a single hit drains a {@link Staggerable}'s poise pool. First rule that applies wins:
 * <ol>
 *   <li>An explicit value a {@link HitWindow} staged ({@link HitWindow#poiseDamage}).</li>
 *   <li>A <b>mob</b>'s hit, melee or projectile: its damage × {@code mob_poise_per_damage}
 *       ({@link DeluxeServerConfig}). Most mobs carry their weapon in the model, not the hand, so the
 *       weapon rule below would count every one of them as a bare fist and no mob would ever break
 *       another's guard.</li>
 *   <li>A <b>player</b>'s melee hit: the weapon in hand — a datapack's {@code deluxelib/weapon_poise} value,
 *       else one a mod {@linkplain #register registered}, else its class (see the constants) — scaled by
 *       how charged the swing was ({@code getAttackStrengthScale}), Elden-Ring-style.</li>
 *   <li>A player's projectile: a {@link ThrownWeapon} counts as its weapon, anything else as
 *       {@link #RANGED}.</li>
 *   <li>No attacker (fire, falls): no poise.</li>
 * </ol>
 * Poise is computed pre-mitigation, in {@code LivingHurtEvent}, so armor never doubles as stagger
 * resistance. A blocked hit drains the result times the guard's {@code blockedPoiseFactor}.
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

    private static final Map<Item, Float> REGISTERED = new ConcurrentHashMap<>();

    private WeaponPoise() {}

    /**
     * The poise one of your weapons drains per fully-charged hit, for a mod to call from its common
     * setup. A datapack's {@code deluxelib/weapon_poise} value for the same item wins, so a modpack can
     * retune it.
     */
    public static void register(ItemLike item, float poise) {
        if (!(poise >= 0.0F)) {
            throw new IllegalArgumentException("Weapon poise must be 0 or more, got " + poise);
        }
        REGISTERED.put(item.asItem(), poise);
    }

    /**
     * Poise damage for one hit of {@code amount} damage on {@code target}, before the guard-block
     * reduction; see the class comment for the rules. Consumes any value a {@link HitWindow} staged.
     */
    public static float forHit(DamageSource source, Staggerable target, float amount) {
        float staged = target.poise().consumeStagedPoise();
        if (staged >= 0.0F) {
            return staged;
        }
        if (source.getEntity() instanceof LivingEntity && !(source.getEntity() instanceof Player)) {
            return MobPoise.fromDamage(amount, DeluxeServerConfig.mobPoisePerDamage());
        }
        return baseFor(source) * chargeMultiplier(source);
    }

    /**
     * The 1.0.0 rule, for callers that don't know the hit's damage: every attacker, mob or player, by the
     * weapon in hand. Prefer {@link #forHit(DamageSource, Staggerable, float)}.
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
            return source.getDirectEntity() instanceof ThrownWeapon thrown
                    ? weaponValue(thrown.getWeaponStack(), RANGED)
                    : RANGED;
        }
        Entity attacker = source.getEntity();
        if (attacker instanceof LivingEntity living) {
            ItemStack stack = living.getMainHandItem();
            return weaponValue(stack, classValue(stack.getItem()));
        }
        return 0.0F; // no living attacker and not a projectile → environmental, no poise
    }

    /**
     * Poise of {@code stack} as a weapon: the datapack table, else the value registered in code, else
     * {@code fallback}.
     */
    public static float weaponValue(ItemStack stack, float fallback) {
        Item item = stack.getItem();
        ResourceLocation id = ForgeRegistries.ITEMS.getKey(item);
        if (id == null) {
            return REGISTERED.getOrDefault(item, fallback);
        }
        return WeaponPoiseData.table().resolve(id.toString(),
                tag -> stack.is(TagKey.create(Registries.ITEM, new ResourceLocation(tag))),
                REGISTERED.get(item), fallback);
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

    private static float classValue(Item item) {
        // AxeItem extends DiggerItem, so it must be tested before the DiggerItem catch-all.
        if (item instanceof AxeItem)     return AXE;
        if (item instanceof TridentItem) return TRIDENT;
        if (item instanceof SwordItem)   return SWORD;
        if (item instanceof DiggerItem)  return TOOL;
        return UNARMED;
    }

    private static boolean isProjectile(DamageSource source) {
        return source.is(DamageTypeTags.IS_PROJECTILE) || source.getDirectEntity() instanceof Projectile;
    }
}
