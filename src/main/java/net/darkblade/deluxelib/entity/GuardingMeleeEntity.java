package net.darkblade.deluxelib.entity;

import net.darkblade.deluxelib.DeluxeLib;
import net.darkblade.deluxelib.anim.IAnimateable;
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
public abstract class GuardingMeleeEntity extends PathfinderMob implements IAnimateable, Enemy {

    private static final EntityDataAccessor<Boolean> DATA_IS_MOVING =
            SynchedEntityData.defineId(GuardingMeleeEntity.class, EntityDataSerializers.BOOLEAN);

    /** Subclasses assign their configured {@link GuardedMeleeAttackGoal} here in registerGoals(). */
    protected GuardedMeleeAttackGoal guardGoal;

    private final MovementHysteresis movementHysteresis = new MovementHysteresis();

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
    }

    @Override
    public void aiStep() {
        super.aiStep();
        if (!this.level().isClientSide) {
            boolean moving = this.movementHysteresis.tick(
                    this.getDeltaMovement().horizontalDistanceSqr() > 2.5E-7);
            if (moving != this.entityData.get(DATA_IS_MOVING)) {
                this.entityData.set(DATA_IS_MOVING, moving);
            }
        }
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

    /** True while the entity is in a damage-immunity window (driven by its animations — see
     *  {@link net.darkblade.deluxelib.anim.MobAnimator#isInvulnerable()}) and {@code source} is
     *  within the shield's frontal arc. The window (omnidirectional) says <em>when</em> the shield
     *  is up; this arc says <em>from where</em> it covers — hits from behind or the flanks still
     *  land, so circling around the shield works. Mobs must tag their guard/blocking animations
     *  with {@code invulnerable()} for this to trigger. */
    public boolean isGuardingFrontal(@Nullable Entity source) {
        if (source == null || !this.getAnimator().isInvulnerable()) {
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
        this.getAnimator().tickDeath();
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
