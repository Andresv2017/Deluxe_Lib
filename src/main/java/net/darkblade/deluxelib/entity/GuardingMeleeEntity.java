package net.darkblade.deluxelib.entity;

import net.darkblade.deluxelib.DeluxeLib;
import net.darkblade.deluxelib.anim.Animatable;
import net.darkblade.deluxelib.combat.PoiseTracker;
import net.darkblade.deluxelib.combat.Staggerable;
import net.darkblade.deluxelib.combat.WeaponPoise;
import net.darkblade.deluxelib.entity.ai.goal.GuardedMeleeAttackGoal;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraftforge.event.entity.ProjectileImpactEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Base for melee mobs built around {@link GuardedMeleeAttackGoal}'s chase/guard/engage cycle.
 * Provides the shared "shield blocks frontal damage while guarding" behavior (melee + projectile
 * bounce) so it doesn't need to be reimplemented per mob. Subclasses still configure their own
 * goal instance (reach, damage, guard distance, attack animations) and animations — those vary
 * too much per mob to usefully share.
 */
public abstract class GuardingMeleeEntity extends PathfinderMob implements Animatable, Enemy, Staggerable {

    private static final EntityDataAccessor<Boolean> DATA_IS_MOVING =
            SynchedEntityData.defineId(GuardingMeleeEntity.class, EntityDataSerializers.BOOLEAN);
    /** Poise as a 0..1 fraction, synced to the client purely so the {@code /deluxelib debug poise}
     * bar can render it (poise logic itself is server-only). 0 while staggered = broken. */
    private static final EntityDataAccessor<Float> DATA_POISE_FRACTION =
            SynchedEntityData.defineId(GuardingMeleeEntity.class, EntityDataSerializers.FLOAT);

    /** Subclasses assign their configured {@link GuardedMeleeAttackGoal} here in registerGoals(). */
    protected GuardedMeleeAttackGoal guardGoal;

    private final MovementHysteresis movementHysteresis = new MovementHysteresis();

    /** Desplazamiento horizontal al cuadrado por encima del cual se considera que se mueve. */
    private static final double MOVE_EPSILON_SQR = 2.5E-7;
    private final PoiseTracker poise = new PoiseTracker(this);

    /** Client-only eased display value for the debug bar, so it glides toward the synced target
     * instead of snapping (a hit or a stagger drops the target instantly). {@code prev} is last
     * tick's value; the renderer lerps prev→current by partialTick for frame-smooth motion. -1 =
     * not seeded yet, so the first frame jumps straight to the real fraction. */
    private float clientPoiseDisplay = -1.0F;
    private float clientPoiseDisplayPrev = -1.0F;
    /** Fraction of the remaining gap closed per client tick (exponential ease). Higher = snappier. */
    private static final float POISE_DISPLAY_EASE = 0.3F;

    protected GuardingMeleeEntity(@NotNull EntityType<? extends GuardingMeleeEntity> type, @NotNull Level level) {
        super(type, level);
    }

    /** Not a vanilla Monster subclass: without this, Mob#shouldDropExperience defaults to false
     *  and these mobs would drop no XP. Override to change per-mob. */
    @Override
    public boolean shouldDropExperience() {
        return true;
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(DATA_IS_MOVING, false);
        this.entityData.define(DATA_POISE_FRACTION, 1.0F);
    }

    @Override
    public void aiStep() {
        super.aiStep();
        if (!this.level().isClientSide) {
            boolean moving = this.movementHysteresis.tick(this, MOVE_EPSILON_SQR);
            if (moving != this.entityData.get(DATA_IS_MOVING)) {
                this.entityData.set(DATA_IS_MOVING, moving);
            }
            // Sync poise for the debug bar. Empty (0) while staggered so the bar reads "broken".
            this.entityData.set(DATA_POISE_FRACTION, this.isStaggered() ? 0.0F : this.poise().fraction());
        } else {
            this.tickPoiseDisplay();
        }
    }

    /** Client-side: ease the displayed bar fraction toward the synced target, once per tick. */
    private void tickPoiseDisplay() {
        float target = this.entityData.get(DATA_POISE_FRACTION);
        if (this.clientPoiseDisplay < 0.0F) {
            this.clientPoiseDisplay = target;   // first frame: no glide, start at the real value
        }
        this.clientPoiseDisplayPrev = this.clientPoiseDisplay;
        this.clientPoiseDisplay = Mth.lerp(POISE_DISPLAY_EASE, this.clientPoiseDisplay, target);
    }

    /** Raw synced poise as 0..1 (0 = broken/staggered). Prefer {@link #getPoiseFractionClient(float)}
     * for rendering — this one snaps. */
    public float getPoiseFractionClient() {
        return this.entityData.get(DATA_POISE_FRACTION);
    }

    /** Eased poise fraction for the debug bar, interpolated prev→current by {@code partialTick} so it
     * moves smoothly between ticks instead of snapping to the synced value. */
    public float getPoiseFractionClient(float partialTick) {
        if (this.clientPoiseDisplay < 0.0F) {
            return this.entityData.get(DATA_POISE_FRACTION);
        }
        return Mth.lerp(partialTick, this.clientPoiseDisplayPrev, this.clientPoiseDisplay);
    }

    /**
     * True while walking on the ground, with hysteresis (see {@link MovementHysteresis}).
     * Use in idle/walk/run play conditions instead of checking deltaMovement directly — deltaMovement
     * isn't reliably synced to the client for mobs, so a raw check evaluates differently on each
     * side and flickers between idle/walk every few ticks.
     */
    public boolean isMoving() { return this.entityData.get(DATA_IS_MOVING); }

    /** Half-width of the shield's blocking arc, in degrees either side of facing. Override to
     *  give a mob a narrower or wider shield coverage. */
    protected float getShieldArcDegrees() {
        return 75.0F;
    }

    @Override
    public @NotNull PoiseTracker poise() {
        return this.poise;
    }

    /** Fraction of a blocked hit's damage that still drains poise — the shield absorbs the HP but
     *  not the impact. Override to make a mob's guard tougher (lower) or more brittle (higher). */
    protected float blockedPoiseFactor() {
        return 0.5F;
    }

    /** True while the entity is in a damage-immunity window (driven by its animations — see
     *  {@link net.darkblade.deluxelib.anim.MobAnimator#isInvulnerable()}) and {@code source} is
     *  within the shield's frontal arc. The window (omnidirectional) says <em>when</em> the shield
     *  is up; this arc says <em>from where</em> it covers — hits from behind or the flanks still
     *  land, so circling around the shield works. Mobs must tag their guard/blocking animations
     *  with {@code invulnerable()} for this to trigger. */
    public boolean isGuardingFrontal(@Nullable Entity source) {
        if (source == null || !this.animator().isInvulnerable()) {
            return false;
        }
        double dx = source.getX() - this.getX();
        double dz = source.getZ() - this.getZ();
        if (dx * dx + dz * dz < 1.0E-4) {
            return false;
        }
        float angleToSource = (float) (Mth.atan2(dz, dx) * (180.0 / Math.PI)) - 90.0F;
        float diff = Math.abs(Mth.wrapDegrees(angleToSource - this.getYRot()));
        return diff <= this.getShieldArcDegrees();
    }

    @Override
    public boolean hurt(@NotNull DamageSource source, float amount) {
        if (this.isGuardingFrontal(source.getEntity())) {
            // Blocked: no HP damage, but the impact still drains poise (reduced). Enough pressure on
            // the raised shield breaks the guard (stagger) — routed here because a successful block
            // returns before super.hurt(), so PoiseEvents' LivingHurtEvent never sees it. Uses the
            // same weapon-based poise as an open hit (a blocked axe pressures the shield more than a
            // blocked arrow), scaled down by blockedPoiseFactor.
            this.applyPoiseDamage(WeaponPoise.forHit(source, this) * this.blockedPoiseFactor(), source);
            this.level().playSound(null, this.blockPosition(), SoundEvents.SHIELD_BLOCK,
                    this.getSoundSource(), 1.0F, 0.9F + this.random.nextFloat() * 0.2F);
            return false;
        }
        return super.hurt(source, amount);
    }

    /** Corpse lingers until the death variant registered via
     * {@code MobAnimator#registerDeath} finishes (vanilla removes at 20 ticks). */
    @Override
    protected void tickDeath() {
        this.animator().tickDeath();
    }

    @Mod.EventBusSubscriber(modid = DeluxeLib.ID)
    public static final class ShieldEvents {
        @SubscribeEvent
        public static void onProjectileImpact(@NotNull ProjectileImpactEvent event) {
            Projectile projectile = event.getProjectile();
            if (!(event.getRayTraceResult() instanceof EntityHitResult hit)) {
                return;
            }
            if (!(hit.getEntity() instanceof GuardingMeleeEntity guarding) || guarding.level().isClientSide) {
                return;
            }
            if (!guarding.isGuardingFrontal(projectile)) {
                return;
            }
            event.setCanceled(true);
            projectile.setDeltaMovement(0.0, -0.05, 0.0);
            projectile.hasImpulse = true;
            guarding.level().playSound(null, guarding.blockPosition(), SoundEvents.SHIELD_BLOCK,
                    guarding.getSoundSource(), 1.0F, 1.1F + guarding.random.nextFloat() * 0.2F);
        }
    }
}
