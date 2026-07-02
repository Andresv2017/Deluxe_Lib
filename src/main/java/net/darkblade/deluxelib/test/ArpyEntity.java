package net.darkblade.deluxelib.test;

import net.darkblade.deluxelib.anim.*;
import net.darkblade.deluxelib.entity.AbstractFlyingEntity;
import net.darkblade.deluxelib.entity.IArmoredEntity;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.*;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.NotNull;

public class ArpyEntity extends AbstractFlyingEntity implements IAnimateable<ArpyEntity>, IArmoredEntity {

    private static final EntityDataAccessor<Boolean> DATA_IS_DIVING =
            SynchedEntityData.defineId(ArpyEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> IS_ARMORED =
            SynchedEntityData.defineId(ArpyEntity.class, EntityDataSerializers.BOOLEAN);

    private final MobAnimator<ArpyEntity> animator = new MobAnimator<>(this);

    // -----------------------------------------------------------------------
    // Construction & attributes
    // -----------------------------------------------------------------------
    public ArpyEntity(EntityType<? extends ArpyEntity> type, Level level) {
        super(type, level);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 20.0)
                .add(Attributes.MOVEMENT_SPEED, 0.25)
                .add(Attributes.FLYING_SPEED, 0.55)
                .add(Attributes.ATTACK_DAMAGE, 4.0);
    }

    // -----------------------------------------------------------------------
    // Synced data
    // -----------------------------------------------------------------------
    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(DATA_IS_DIVING, false);
        this.entityData.define(IS_ARMORED, false);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putBoolean("Armored", this.isArmored());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("Armored")) {
            this.setArmored(tag.getBoolean("Armored"));
        }
    }

    @Override
    public boolean isArmored() {return this.entityData.get(IS_ARMORED);}

    @Override
    public void setArmored(boolean armored) {this.entityData.set(IS_ARMORED, armored);}

    public boolean isDiving() { return this.entityData.get(DATA_IS_DIVING); }
    public void setDiving(boolean v) { this.entityData.set(DATA_IS_DIVING, v); }

    // -----------------------------------------------------------------------
    // AbstractFlyingEntity config overrides
    // -----------------------------------------------------------------------
    @Override
    protected double getMinFlightAltitude() { return 6.0; }

    @Override
    protected double getMaxFlightY() { return 20.0; }

    @Override
    protected double getWanderHorizontalRadius() { return 24.0; }

    @Override
    protected int computeGroundRestTicks() { return 120 + this.random.nextInt(80); }

    @Override
    protected int computeMaxFlightTicks() { return 200 + this.random.nextInt(160); }

    @Override
    protected double getLandingDescentSpeed() { return 0.06; }

    @Override
    protected double getTakeoffLiftSpeed() { return 0.08; }

    /**
     * Trigger the landing animation when ~0.8 blocks above the ground.
     * At 0.06 blocks/tick descent the entity touches down in ~13 ticks (0.65 s),
     * so the 0.5 s landing animation finishes just as the entity hits the ground.
     */
    @Override
    protected double getLandingApproachAltitude() { return 0.75; }

    // -----------------------------------------------------------------------
    // Animation hooks — called by AbstractFlyingEntity at lifecycle transitions
    // -----------------------------------------------------------------------
    @Override
    protected void onTakeoffBegin() {
        this.animator.play(this.animator.getByName("take_off"));
    }

    @Override
    protected void onLandingBegin() {
        this.animator.play(this.animator.getByName("landing"));
    }

    @Override
    protected void onLandingComplete() {
        this.animator.play(this.animator.getByName("idle_ground"));
    }

    // -----------------------------------------------------------------------
    // Goals — use base goals + override completion conditions for animations
    // -----------------------------------------------------------------------
    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        // Flight lifecycle goals (priorities 1 / 2 / 3)
        this.goalSelector.addGoal(1, new ArpyTakeoffGoal());
        this.goalSelector.addGoal(2, new FlightWanderGoal());
        this.goalSelector.addGoal(3, new ArpyLandingGoal());
        // Ground behaviour — only runs when not flying (FlightWanderGoal holds MOVE while airborne)
        this.goalSelector.addGoal(4, new WaterAvoidingRandomStrollGoal(this, 0.8));
        this.goalSelector.addGoal(5, new LookAtPlayerGoal(this, Player.class, 8.0F));
        this.goalSelector.addGoal(6, new RandomLookAroundGoal(this));
    }

    /** Waits for the take_off animation to finish before entering the soaring phase. */
    private class ArpyTakeoffGoal extends TakeoffGoal {
        @Override
        protected boolean shouldCompleteTakeoff() {
            return !animator.isPlaying("take_off");
        }
    }

    /**
     * Landing completes only when the entity physically touches the ground — the animation
     * plays during descent and ground contact is the real completion signal.
     * (The animation is short enough that it finishes before touchdown.)
     */
    private class ArpyLandingGoal extends LandingGoal {
        @Override
        protected boolean shouldCompleteLanding() {
            return super.shouldCompleteLanding();
        }
    }

    // -----------------------------------------------------------------------
    // IAnimateable
    // -----------------------------------------------------------------------
    @Override
    public @NotNull MobAnimator<ArpyEntity> getAnimator() {
        return this.animator;
    }

    @Override
    public void initAnimations() {
        SimpleAnimation idleGround = new SimpleAnimation("idle_ground",
                new AnimData(() -> ArpyAnimation.idle_ground), Loop.CYCLE, 0, 3, 1.0F);
        SimpleAnimation walk = new SimpleAnimation("walk",
                new AnimData(() -> ArpyAnimation.walk), Loop.CYCLE, 0, 2, 1.0F);
        SimpleAnimation takeOff = new SimpleAnimation("take_off",
                new AnimData(() -> ArpyAnimation.take_off), Loop.ONCE, 0, 0, 1.5F);
        SimpleAnimation idleFly = new SimpleAnimation("idle_fly",
                new AnimData(() -> ArpyAnimation.idle_fly), Loop.CYCLE, 0, 3, 1.0248F);
        SimpleAnimation flySprint = new SimpleAnimation("fly_sprint",
                new AnimData(() -> ArpyAnimation.fly_sprint), Loop.CYCLE, 0, 2, 1.0248F);
        SimpleAnimation flySprintAngry = new SimpleAnimation("fly_sprint_angry",
                new AnimData(() -> ArpyAnimation.fly_sprint_angry), Loop.CYCLE, 0, 1, 1.0248F);
        SimpleAnimation diveAttack = new SimpleAnimation("dive_attack",
                new AnimData(() -> ArpyAnimation.dive_attack), Loop.CYCLE, 0, 0, 1.0417F);
        SimpleAnimation diveReturn = new SimpleAnimation("dive_attack_return",
                new AnimData(() -> ArpyAnimation.dive_attack_return), Loop.ONCE, 0, 0, 0.5F);
        SimpleAnimation landing = new SimpleAnimation("landing",
                new AnimData(() -> ArpyAnimation.landing), Loop.ONCE, 0, 0, 0.5F);

        // Ground animations — only play when not flying
        idleGround.setPlayCondition(anim ->
                !this.isFlying()
                && this.getDeltaMovement().horizontalDistanceSqr() <= 2.5E-7);

        walk.setPlayCondition(anim ->
                !this.isFlying()
                && this.getDeltaMovement().horizontalDistanceSqr() > 2.5E-7);

        // Fly cycle — uses smoothed speed (isFlyingMoving) to prevent instant flicker between
        // idle_fly and fly_sprint. ~2.5s hold timer before transitioning back to idle_fly.
        idleFly.setPlayCondition(anim ->
                this.isFlying()
                && !this.isDiving()
                && !this.isTakingOff()
                && !this.isLanding()
                && !this.isFlyingMoving());

        flySprint.setPlayCondition(anim ->
                this.isFlying()
                && !this.isDiving()
                && !this.isAggressive()
                && !this.isTakingOff()
                && !this.isLanding()
                && this.isFlyingMoving());

        flySprintAngry.setPlayCondition(anim ->
                this.isFlying()
                && !this.isDiving()
                && this.isAggressive()
                && !this.isTakingOff()
                && !this.isLanding()
                && this.isFlyingMoving());

        diveAttack.setPlayCondition(anim -> this.isDiving());

        this.animator.register(idleGround, walk, takeOff, idleFly, flySprint,
                flySprintAngry, diveAttack, diveReturn, landing);
    }
}
