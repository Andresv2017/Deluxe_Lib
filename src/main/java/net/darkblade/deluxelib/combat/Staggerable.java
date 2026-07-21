package net.darkblade.deluxelib.combat;

import net.darkblade.deluxelib.anim.Animatable;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.Nullable;

/**
 * A poise/stagger ("stance break") capability, layered on top of any entity. An implementer keeps a
 * {@link PoiseTracker}; incoming hits drain it by a {@linkplain WeaponPoise weapon-based} amount (or
 * an explicit value staged by a {@link HitWindow}), and when it breaks the entity is staggered — a
 * brief animation + vulnerability window driven entirely through its
 * {@link net.darkblade.deluxelib.anim.MobAnimator}.
 *
 * <p>Guard break is just a specialization: a guarding mob feeds <em>reduced</em> poise from blocked
 * frontal hits, so enough pressure on a raised shield eventually breaks the stance the same way a
 * flurry breaks an unguarded mob's poise. One pool, two ways to fill it.
 *
 * <p>The default methods assume the implementer is also a {@link LivingEntity} and (for the stagger
 * itself) an {@link Animatable} — every DeluxeLib mob is both. An entity only has to expose a
 * {@link PoiseTracker} and {@code registerStagger(...)} its animations; feeding, regen and the
 * break→stagger bridge are handled here + {@link PoiseEvents}.
 */
public interface Staggerable {

    /** The entity's poise pool. Return a stable per-entity field (created once, e.g.
     * {@code new PoiseTracker(this)}). */
    PoiseTracker poise();

    // --- Tuning (override per mob) ---------------------------------------------------------------

    /** Full poise value. Bigger = harder to stagger. */
    default float maxPoise() { return 20.0F; }

    /** Ticks without taking a poise hit before poise starts regenerating. */
    default int poiseRegenDelayTicks() { return 60; }

    /** Poise recovered per tick once regen has started (before the health scaling below). */
    default float poiseRegenPerTick() { return 0.5F; }

    /**
     * Sekiro-style coupling: poise regenerates slower the lower the entity's health is, so a mob
     * you've already worn down is easier to stance-break — the punish feels earned. Scales the
     * {@linkplain #poiseRegenPerTick per-tick regen} from 25% (near death) up to 100% (full health).
     * Override to return {@code 1.0F} to opt out of the coupling.
     */
    default float poiseRegenHealthScale() {
        if (!(this instanceof LivingEntity self) || self.getMaxHealth() <= 0.0F) {
            return 1.0F;
        }
        float hp = Mth.clamp(self.getHealth() / self.getMaxHealth(), 0.0F, 1.0F);
        return 0.25F + 0.75F * hp;
    }

    /** Extra damage taken while staggered — a riposte/critical window. 1.0 = no bonus. */
    default float staggeredDamageMultiplier() { return 1.0F; }

    // --- Runtime (provided; rarely overridden) ---------------------------------------------------

    /** True while the entity is in its stagger window (a stagger animation is playing). */
    default boolean isStaggered() {
        return this instanceof Animatable<?> a && a.animator().isStaggering();
    }

    /** Per-tick upkeep: poise regen + firing any stagger that was deferred by hyper-armor. Called
     * automatically by {@link PoiseEvents}; server-side only. */
    default void tickPoise() {
        this.poise().tick();
        if (this instanceof Animatable<?> a && a.animator().tickStagger()) {
            this.onStaggerStart();
        }
    }

    /**
     * Drain {@code amount} poise and, if that breaks the pool, request a stagger. No-op on the
     * client, while already staggered (can't re-break an open stance), or for non-living
     * implementers. The request is deferred by the animator if a hyper-armor action is mid-play —
     * in which case {@link #onStaggerStart()} fires later from {@link #tickPoise()}.
     */
    default void applyPoiseDamage(float amount, @Nullable DamageSource cause) {
        if (!(this instanceof LivingEntity self) || self.level().isClientSide) {
            return;
        }
        // A lethal hit shouldn't request a stagger: the death animation (top priority) owns the
        // entity from here, and a pending/deferred stagger on a corpse would fight it.
        if (self.isDeadOrDying()) {
            return;
        }
        if (this.isStaggered()) {
            return;
        }
        if (this.poise().damage(amount) && this instanceof Animatable<?> a && a.animator().requestStagger()) {
            this.onStaggerStart();
        }
    }

    /** Fired server-side the instant a stagger actually begins (after any hyper-armor deferral).
     * Default: a shield-break sound + a burst of crit particles. Override for a custom cue. */
    default void onStaggerStart() {
        if (!(this instanceof LivingEntity self) || self.level().isClientSide) {
            return;
        }
        self.level().playSound(null, self.blockPosition(), SoundEvents.SHIELD_BREAK,
                self.getSoundSource(), 1.0F, 0.7F + self.getRandom().nextFloat() * 0.2F);
        if (self.level() instanceof ServerLevel serverLevel) {
            serverLevel.sendParticles(ParticleTypes.CRIT,
                    self.getX(), self.getY() + self.getBbHeight() * 0.7, self.getZ(),
                    14, 0.3, 0.3, 0.3, 0.15);
        }
    }
}
