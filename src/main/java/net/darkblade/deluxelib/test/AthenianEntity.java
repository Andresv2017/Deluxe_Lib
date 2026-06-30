package net.darkblade.deluxelib.test;

import net.darkblade.deluxelib.DeluxeLib;
import net.darkblade.deluxelib.anim.AnimData;
import net.darkblade.deluxelib.anim.IAnimateable;
import net.darkblade.deluxelib.anim.Loop;
import net.darkblade.deluxelib.anim.MobAnimator;
import net.darkblade.deluxelib.anim.SimpleAnimation;
import net.darkblade.deluxelib.entity.ai.goal.GuardedMeleeAttackGoal;
import net.darkblade.deluxelib.entity.ai.pathing.DirectionalMoveControl;
import net.darkblade.deluxelib.entity.ai.rotation.SmoothBodyRotationControl;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Husk;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraftforge.event.entity.ProjectileImpactEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

public class AthenianEntity extends Monster implements IAnimateable {

    private final MobAnimator<AthenianEntity> animator;
    private boolean nextAttackIsSlice = false;
    private GuardedMeleeAttackGoal guardGoal;

    public AthenianEntity(EntityType<? extends AthenianEntity> type, Level level) {
        super(type, level);
        this.animator = new MobAnimator<>(this);
        this.moveControl = new DirectionalMoveControl<>(this).setTurnSpeed(7.0F).setCombatTurnSpeed(50.0F);
        this.bodyRotationControl = new SmoothBodyRotationControl<>(this);
        this.setMaxUpStep(1.0F);
    }


    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
            .add(Attributes.MAX_HEALTH, 30.0)
            .add(Attributes.MOVEMENT_SPEED, 0.22)
            .add(Attributes.ATTACK_DAMAGE, 5.0)
            .add(Attributes.ARMOR, 4.0);
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.guardGoal = new GuardedMeleeAttackGoal(this, 1.8)
            .reach(3.0F)
            .guardDistance(6.0F)
            .guardDuration(40, 80)
            .cooldown(10)
            .attackAnimations("attack", "attack_slice")
            .onAttack((enemy, animator) -> {
                this.doHurtTarget(enemy);
                boolean useSlice = this.nextAttackIsSlice;
                this.nextAttackIsSlice = !this.nextAttackIsSlice;
                animator.play(animator.getByName(useSlice ? "attack_slice" : "attack"));
                return useSlice ? 15 : 10; // attack_slice = 0.744s, attack = 0.5s
            });
        this.goalSelector.addGoal(1, this.guardGoal);
        this.goalSelector.addGoal(4, new LookAtPlayerGoal(this, Player.class, 8.0F));
        this.goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.8));
        this.goalSelector.addGoal(6, new RandomLookAroundGoal(this));

        this.targetSelector.addGoal(1, new NearestAttackableTargetGoal<>(this, Husk.class, true));
        this.targetSelector.addGoal(2, new HurtByTargetGoal(this));
    }

    @Override
    public @NotNull MobAnimator<AthenianEntity> getAnimator() {
        return this.animator;
    }

    /** Half-width of the shield's blocking arc, in degrees either side of facing. */
    private static final float SHIELD_ARC_DEGREES = 75.0F;

    /** True while guarding and {@code source} is within the shield's frontal arc. Hits from
     *  behind or the flanks aren't covered — circling around the shield still works. */
    public boolean isGuardingFrontal(@Nullable Entity source) {
        if (this.guardGoal == null || !this.guardGoal.isGuarding() || source == null) {
            return false;
        }
        double dx = source.getX() - this.getX();
        double dz = source.getZ() - this.getZ();
        if (dx * dx + dz * dz < 1.0E-4) {
            return false;
        }
        float angleToSource = (float) (Mth.atan2(dz, dx) * (180.0 / Math.PI)) - 90.0F;
        float diff = Math.abs(Mth.wrapDegrees(angleToSource - this.getYRot()));
        return diff <= SHIELD_ARC_DEGREES;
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

    @Mod.EventBusSubscriber(modid = DeluxeLib.ID)
    public static final class ShieldEvents {
        @SubscribeEvent
        public static void onProjectileImpact(@NotNull ProjectileImpactEvent event) {
            Projectile projectile = event.getProjectile();
            if (!(event.getRayTraceResult() instanceof EntityHitResult hit)) {
                return;
            }
            if (!(hit.getEntity() instanceof AthenianEntity athenian) || athenian.level().isClientSide) {
                return;
            }
            if (!athenian.isGuardingFrontal(projectile)) {
                return;
            }
            event.setCanceled(true);
            projectile.setDeltaMovement(0.0, -0.05, 0.0);
            projectile.hasImpulse = true;
            athenian.level().playSound(null, athenian.blockPosition(), SoundEvents.SHIELD_BLOCK,
                    athenian.getSoundSource(), 1.0F, 1.1F + athenian.random.nextFloat() * 0.2F);
        }
    }

    @Override
    public void initAnimations() {
        AnimData idleData       = new AnimData(() -> AthenianAnimation.IDLE);
        AnimData walkData       = new AnimData(() -> AthenianAnimation.WALK);
        AnimData runData        = new AnimData(() -> AthenianAnimation.RUN);
        AnimData attackData     = new AnimData(() -> AthenianAnimation.ATTACK);
        AnimData attackSliceData = new AnimData(() -> AthenianAnimation.ATTACK_SLICE);
        AnimData guardData      = new AnimData(() -> AthenianAnimation.GUARD);
        AnimData guardLeftData  = new AnimData(() -> AthenianAnimation.GUARD_LEFT);
        AnimData guardRightData = new AnimData(() -> AthenianAnimation.GUARD_RIGHT);

        SimpleAnimation idle        = new SimpleAnimation("idle",         idleData,        Loop.CYCLE, 0, 3, 2.0F);
        SimpleAnimation walk        = new SimpleAnimation("walk",         walkData,        Loop.CYCLE, 0, 2, 1.3514F);
        SimpleAnimation run         = new SimpleAnimation("run",          runData,         Loop.CYCLE, 0, 1, 0.5F);
        SimpleAnimation attack      = new SimpleAnimation("attack",       attackData,      Loop.ONCE,  0, 0, 0.5F);
        SimpleAnimation attackSlice = new SimpleAnimation("attack_slice", attackSliceData, Loop.ONCE,  0, 0, 0.744F);
        SimpleAnimation guard       = new SimpleAnimation("guard",        guardData,       Loop.CYCLE, 0, 0, 2.0F);
        SimpleAnimation guardLeft   = new SimpleAnimation("guard_left",   guardLeftData,   Loop.CYCLE, 0, 0, 2.0F);
        SimpleAnimation guardRight  = new SimpleAnimation("guard_right",  guardRightData,  Loop.CYCLE, 0, 0, 2.0F);
        attack.blockAdditive()
                .onFrame(2, e -> e.playSound(SoundEvents.PLAYER_ATTACK_SWEEP, 1.0f, 1.0f));
        attackSlice.blockAdditive()
                .onFrame(4, e -> e.playSound(SoundEvents.PLAYER_ATTACK_SWEEP, 1.0f, 1.0f));


        walk.setPlayCondition(anim ->
            !this.isAggressive() &&
            (this.getDeltaMovement().horizontalDistanceSqr() > 2.5E-7 || !this.getNavigation().isDone())
        );
        run.setPlayCondition(anim ->
            this.isAggressive() && (this.guardGoal == null || !this.guardGoal.isGuarding())
                && this.getDeltaMovement().horizontalDistanceSqr() > 2.5E-7
        );
        // guard_left/guard_right are time-based stepping loops, not tied to real translation —
        // without a movement check the legs keep cycling even while the navigation waypoint has
        // already been reached and the body is genuinely standing still. "guard" (no stepping,
        // shield just held up) covers the raise beat AND any other moment the mob is guarding
        // but not actually moving.
        guard.setPlayCondition(anim ->
            this.guardGoal != null && this.guardGoal.isGuarding()
                && (this.guardGoal.isRaisingGuard() || this.getDeltaMovement().horizontalDistanceSqr() <= 2.5E-7)
        );
        guardLeft.setPlayCondition(anim ->
            this.guardGoal != null && this.guardGoal.isGuarding() && !this.guardGoal.isRaisingGuard()
                && this.getDeltaMovement().horizontalDistanceSqr() > 2.5E-7
                && this.guardGoal.getStrafeDirection() > 0
        );
        guardRight.setPlayCondition(anim ->
            this.guardGoal != null && this.guardGoal.isGuarding() && !this.guardGoal.isRaisingGuard()
                && this.getDeltaMovement().horizontalDistanceSqr() > 2.5E-7
                && this.guardGoal.getStrafeDirection() < 0
        );

        this.animator.register(idle).register(walk).register(run).register(attack).register(attackSlice)
                     .register(guard).register(guardLeft).register(guardRight);
    }
}
