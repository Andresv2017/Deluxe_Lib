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

public class AthenianEntity extends GuardingMeleeEntity {

    private final MobAnimator<AthenianEntity> animator;
    private boolean nextAttackIsSlice = false;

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
                // Damage lives in each attack's HitWindow (see initAnimations) so it lands on the
                // impact frame and can be dodged — the goal only alternates and triggers the swing.
                boolean useSlice = this.nextAttackIsSlice;
                this.nextAttackIsSlice = !this.nextAttackIsSlice;
                animator.play(animator.getByName(useSlice ? "attack_slice" : "attack"));
                return useSlice ? 15 : 10;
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
        AnimData deathData      = new AnimData(() -> AthenianAnimation.DEATH);
        AnimData death2Data     = new AnimData(() -> AthenianAnimation.DEATH2);

        SimpleAnimation idle        = new SimpleAnimation("idle",         idleData,        Loop.CYCLE, 0, 3, 2.0F);
        SimpleAnimation walk        = new SimpleAnimation("walk",         walkData,        Loop.CYCLE, 0, 2, 1.3514F);
        SimpleAnimation run         = new SimpleAnimation("run",          runData,         Loop.CYCLE, 0, 1, 0.5F);
        SimpleAnimation attack      = new SimpleAnimation("attack",       attackData,      Loop.ONCE,  0, 0, 0.7F);
        SimpleAnimation attackSlice = new SimpleAnimation("attack_slice", attackSliceData, Loop.ONCE,  0, 0, 0.95F);
        SimpleAnimation guard       = new SimpleAnimation("guard",        guardData,       Loop.CYCLE, 0, 0, 2.0F);
        SimpleAnimation guardLeft   = new SimpleAnimation("guard_left",   guardLeftData,   Loop.CYCLE, 0, 0, 2.0F);
        SimpleAnimation guardRight  = new SimpleAnimation("guard_right",  guardRightData,  Loop.CYCLE, 0, 0, 2.0F);
        SimpleAnimation death       = new SimpleAnimation("death",        deathData,       Loop.ONCE,  0, 0, 2.1667F);
        SimpleAnimation death2      = new SimpleAnimation("death2",       death2Data,      Loop.ONCE,  0, 0, 2.0F);

        idle.blendInMs(150).blendOutMs(150);
        walk.blendInMs(150).blendOutMs(150);
        run.blendInMs(150).blendOutMs(150);
        // blockAdditive: a corpse must not keep tracking the player with the look-at layer.
        death.blendInMs(150).blockAdditive();
        death2.blendInMs(150).blockAdditive();

        // Shield blocks whenever it's animated up: the whole guard cycle, plus the tail of an
        // attack where the shield has already swung into the guard position. The trail bridges the
        // 1-tick gap between an attack ending and guard starting. Frontal-arc restriction is applied
        // by GuardingMeleeEntity on top of this omnidirectional window.
        guard.invulnerable();
        guardLeft.invulnerable();
        guardRight.invulnerable();

        attack.blendInMs(200).blendOutMs(300)
                .invulnerableLastTicks(6).invulnerableTrailTicks(2)
                .blockAdditive()
                .onFrame(2, e -> e.playSound(SoundEvents.PLAYER_ATTACK_SWEEP, 1.0f, 1.0f));
        attackSlice.blendInMs(200).blendOutMs(300)
                .invulnerableLastTicks(6).invulnerableTrailTicks(2)
                .blockAdditive()
                .onFrame(4, e -> e.playSound(SoundEvents.PLAYER_ATTACK_SWEEP, 1.0f, 1.0f));

        // attack = long thrust: a thin CAPSULE (the spear) whose spearhead segment travels
        // forward across the window (sweepForward) — near targets are pricked before far ones,
        // and backing straight up dodges it. Tune tick range / reach / anchor with the hitbox
        // debug (/deluxelib debug hitboxes).
        HitWindow.of(4, 7)
                .shape(AttackShape.capsule(1.35F, 0.5F))
                .anchor(0.5F, -0.4F, 1.3F)          // right hand (side < 0 = right)
                .sweepForward(0.3F, 2.5F)           // spearhead extends out
                .damage(5.0F)
                .knockback(0.4F)
                .filter(t -> !(t instanceof GuardingMeleeEntity))
                .applyTo(attack);

        // attack_slice = horizontal sweep: a narrow SECTOR (the blade) that TRAVELS across the
        // arc (sweepAngle) — left side is hit before right, matching the visible edge. Flip the
        // sweepAngle sign if the debug shows it sweeping the wrong way.
        HitWindow.of(5, 11)
                .shape(AttackShape.sector(3.0F, 40.0F))
                .anchor(0.8F, 0.0F, 1.3F)
                .sweepAngle(-70.0F, 70.0F)          // blade travels right → left (matches the anim)
                .damage(6.0F)
                .knockback(0.6F)
                .filter(t -> !(t instanceof GuardingMeleeEntity))
                .applyTo(attackSlice);

        idle.setPlayCondition(anim ->
            !this.isAggressive()
                && this.getDeltaMovement().horizontalDistanceSqr() <= 2.5E-7
                && this.getNavigation().isDone()
        );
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

        this.animator.register(idle).register(walk).register(run).register(attack).register(attackSlice)
                     .register(guard).register(guardLeft).register(guardRight)
                     .registerDeath(death, death2);
    }
}
