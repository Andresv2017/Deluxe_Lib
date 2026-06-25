package net.darkblade.deluxelib.test;

import net.darkblade.deluxelib.anim.AnimData;
import net.darkblade.deluxelib.anim.IAnimateable;
import net.darkblade.deluxelib.anim.Loop;
import net.darkblade.deluxelib.anim.MobAnimator;
import net.darkblade.deluxelib.anim.SimpleAnimation;
import net.darkblade.deluxelib.entity.ai.goal.AnimatableMeleeAttackGoal;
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

public class AthenianEntity extends Monster implements IAnimateable {
    private final MobAnimator<AthenianEntity> animator;
    private boolean nextAttackIsSlice = false;

    public AthenianEntity(EntityType<? extends AthenianEntity> type, Level level) {
        super(type, level);
        this.animator = new MobAnimator<>(this);
        this.moveControl = new DirectionalMoveControl<>(this).setTurnSpeed(7.0F).setCombatTurnSpeed(15.0F);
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
        this.goalSelector.addGoal(1, new AnimatableMeleeAttackGoal(this, 1.8, true)
            .reach(3.0F)
            .cooldown(10)
            .onAttack((enemy, animator) -> {
                this.doHurtTarget(enemy);
                String name = this.nextAttackIsSlice ? "attack_slice" : "attack";
                this.nextAttackIsSlice = !this.nextAttackIsSlice;
                animator.play(animator.getByName(name));
            })
        );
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

    @Override
    public void initAnimations() {
        AnimData idleData       = new AnimData(() -> AthenianAnimation.IDLE);
        AnimData walkData       = new AnimData(() -> AthenianAnimation.WALK);
        AnimData runData        = new AnimData(() -> AthenianAnimation.RUN);
        AnimData attackData     = new AnimData(() -> AthenianAnimation.ATTACK);
        AnimData attackSliceData = new AnimData(() -> AthenianAnimation.ATTACK_SLICE);

        SimpleAnimation idle        = new SimpleAnimation("idle",         idleData,        Loop.CYCLE, 0, 3, 2.0F);
        SimpleAnimation walk        = new SimpleAnimation("walk",         walkData,        Loop.CYCLE, 0, 2, 1.3514F);
        SimpleAnimation run         = new SimpleAnimation("run",          runData,         Loop.CYCLE, 0, 1, 0.5F);
        SimpleAnimation attack      = new SimpleAnimation("attack",       attackData,      Loop.ONCE,  0, 0, 0.5F);
        SimpleAnimation attackSlice = new SimpleAnimation("attack_slice", attackSliceData, Loop.ONCE,  0, 0, 0.744F);
        attack.blockAdditive()
                .onFrame(2, e -> e.playSound(SoundEvents.PLAYER_ATTACK_SWEEP, 1.0f, 1.0f));
        attackSlice.blockAdditive()
                .onFrame(4, e -> e.playSound(SoundEvents.PLAYER_ATTACK_SWEEP, 1.0f, 1.0f));


        walk.setPlayCondition(anim ->
            !this.isAggressive() &&
            (this.getDeltaMovement().horizontalDistanceSqr() > 2.5E-7 || !this.getNavigation().isDone())
        );
        run.setPlayCondition(anim ->
            this.isAggressive() && this.getDeltaMovement().horizontalDistanceSqr() > 2.5E-7
        );

        this.animator.register(idle).register(walk).register(run).register(attack).register(attackSlice);
    }
}
