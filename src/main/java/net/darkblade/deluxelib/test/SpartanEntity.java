package net.darkblade.deluxelib.test;

import net.darkblade.deluxelib.anim.AnimData;
import net.darkblade.deluxelib.anim.Loop;
import net.darkblade.deluxelib.anim.MobAnimator;
import net.darkblade.deluxelib.anim.SimpleAnimation;
import net.darkblade.deluxelib.combat.AttackShape;
import net.darkblade.deluxelib.combat.HitWindow;
import net.darkblade.deluxelib.entity.GuardingMeleeEntity;
import net.darkblade.deluxelib.entity.ai.goal.GuardedMeleeAttackGoal;
import net.darkblade.deluxelib.entity.ai.pathing.DirectionalMoveControl;
import net.darkblade.deluxelib.entity.ai.rotation.SmoothBodyRotationControl;
import net.minecraft.sounds.SoundEvents;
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
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.NotNull;

public class SpartanEntity extends GuardingMeleeEntity {

    private final MobAnimator<SpartanEntity> animator;

    public SpartanEntity(EntityType<? extends SpartanEntity> type, Level level) {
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
                .add(Attributes.ATTACK_DAMAGE, 8.0)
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
                .attackAnimations("attack")
                .onAttack((enemy, animator) -> {
                    animator.play(animator.getByName("attack"));
                    return 10;
                });
        this.goalSelector.addGoal(1, this.guardGoal);
        this.goalSelector.addGoal(4, new LookAtPlayerGoal(this, Player.class, 8.0F));
        this.goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.8));
        this.goalSelector.addGoal(6, new RandomLookAroundGoal(this));

        // Ataca a los Husks por defecto
        this.targetSelector.addGoal(1, new NearestAttackableTargetGoal<>(this, Husk.class, true));
        this.targetSelector.addGoal(2, new HurtByTargetGoal(this));
    }

    @Override
    public @NotNull MobAnimator<SpartanEntity> getAnimator() {
        return this.animator;
    }

    @Override
    public void initAnimations() {
        AnimData idleData       = new AnimData(() -> SpartanAnimation.IDLE);
        AnimData walkData       = new AnimData(() -> SpartanAnimation.WALK);
        AnimData runData        = new AnimData(() -> SpartanAnimation.RUN);
        AnimData attackData     = new AnimData(() -> SpartanAnimation.ATTACK);
        AnimData guardData      = new AnimData(() -> SpartanAnimation.GUARD);
        AnimData guardLeftData  = new AnimData(() -> SpartanAnimation.GUARD_LEFT);
        AnimData guardRightData = new AnimData(() -> SpartanAnimation.GUARD_RIGHT);
        AnimData deathData      = new AnimData(() -> SpartanAnimation.DEATH);
        AnimData death2Data     = new AnimData(() -> SpartanAnimation.DEATH2);

        SimpleAnimation idle        = new SimpleAnimation("idle",         idleData,        Loop.CYCLE, 0, 3, 2.0F);
        SimpleAnimation walk        = new SimpleAnimation("walk",         walkData,        Loop.CYCLE, 0, 2, 1.3514F);
        SimpleAnimation run         = new SimpleAnimation("run",          runData,         Loop.CYCLE, 0, 1, 0.5F);
        SimpleAnimation attack      = new SimpleAnimation("attack",       attackData,      Loop.ONCE,  0, 0, 0.5952F);
        SimpleAnimation guard       = new SimpleAnimation("guard",        guardData,       Loop.CYCLE, 0, 0, 2.0F);
        SimpleAnimation guardLeft   = new SimpleAnimation("guard_left",   guardLeftData,   Loop.CYCLE, 0, 0, 2.0F);
        SimpleAnimation guardRight  = new SimpleAnimation("guard_right",  guardRightData,  Loop.CYCLE, 0, 0, 2.0F);
        SimpleAnimation death       = new SimpleAnimation("death",        deathData,       Loop.ONCE,  0, 0, 2.0F);
        SimpleAnimation death2      = new SimpleAnimation("death2",       death2Data,      Loop.ONCE,  0, 0, 2.0F);

        // Per-animation blend tuning, matching Athenian: responsive locomotion swaps, attacks
        // that commit fast (200ms in) and settle slow out of the swing (300ms out).
        idle.blendInMs(150).blendOutMs(150);
        walk.blendInMs(150).blendOutMs(150);
        run.blendInMs(150).blendOutMs(150);
        // blockAdditive: a corpse must not keep tracking the player with the look-at layer.
        death.blendInMs(150).blockAdditive();
        death2.blendInMs(150).blockAdditive();

        // Shield blocks while guarding. Spartan's attack doesn't recover into the guard pose (its
        // shield stays down through the swing), so only the guard cycle grants immunity — no
        // attack-tail window like Athenian.
        guard.invulnerable();
        guardLeft.invulnerable();
        guardRight.invulnerable();

        attack.blendInMs(200).blendOutMs(300)
                .blockAdditive()
                .onFrame(2, e -> e.playSound(SoundEvents.PLAYER_ATTACK_SWEEP, 1.0f, 1.0f));

        // Damage window: a frontal sector active over the impact ticks of the swing. Values are
        // a starting point — tune the tick range (5-7), reach and arc live with the hitbox debug
        // (/deluxelib debug hitboxes). Skips fellow guarding mobs so Spartans don't hit each other.
        HitWindow.of(5, 7)
                .shape(AttackShape.sector(2.2F, 120.0F))
                .anchor(1.0F, 0.0F, 1.0F)
                .damage(8.0F)
                .knockback(0.5F)
                .filter(t -> !(t instanceof GuardingMeleeEntity))
                .applyTo(attack);

        walk.setPlayCondition(anim ->
                !this.isAggressive() &&
                        (this.getDeltaMovement().horizontalDistanceSqr() > 2.5E-7 || !this.getNavigation().isDone())
        );
        run.setPlayCondition(anim ->
                this.isAggressive() && (this.guardGoal == null || !this.guardGoal.isGuarding())
                        && this.getDeltaMovement().horizontalDistanceSqr() > 2.5E-7
        );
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

        this.animator.register(idle).register(walk).register(run).register(attack)
                .register(guard).register(guardLeft).register(guardRight)
                .registerDeath(death, death2);
    }
}