package net.darkblade.deluxelib.test;

import net.darkblade.deluxelib.anim.*;
import net.darkblade.deluxelib.combat.AttackShape;
import net.darkblade.deluxelib.combat.HitWindow;
import net.darkblade.deluxelib.entity.AbstractFlyingEntity;
import net.darkblade.deluxelib.entity.IArmoredEntity;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.*;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.monster.Husk;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;

import java.util.EnumSet;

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
    protected double getMaxFlightAltitude() { return 12.0; }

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
     * Trigger the landing animation ~0.45 blocks above the ground. The flare descent sinks at
     * ~0.03 blocks/tick near the ground and completes at 0.1, so the remaining ~0.35 blocks take
     * ~11 ticks — the 10-tick landing animation ends right at touchdown instead of finishing
     * mid-air and dropping back to the glide pose (which read as a second landing flare).
     */
    @Override
    protected double getLandingApproachAltitude() { return 0.45; }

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
        // Flight lifecycle + combat goals. Dive attack sits above wander so a target preempts
        // idle wandering; it holds MOVE, so wander/landing can't run while engaging.
        this.goalSelector.addGoal(1, new ArpyTakeoffGoal());
        this.goalSelector.addGoal(2, new DiveAttackGoal());
        this.goalSelector.addGoal(3, new FlightWanderGoal());
        this.goalSelector.addGoal(4, new ArpyLandingGoal());
        // Ground behaviour — only runs when not flying (flight goals hold MOVE while airborne).
        // Short stroll interval: the ground rest lasts only ~6-10s and the vanilla default
        // (avg one attempt per 6s) usually loses the race against takeoff, leaving the arpy
        // standing idle for the whole rest.
        WaterAvoidingRandomStrollGoal groundStroll = new WaterAvoidingRandomStrollGoal(this, 0.8);
        groundStroll.setInterval(25);
        this.goalSelector.addGoal(5, groundStroll);
        this.goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 8.0F));
        this.goalSelector.addGoal(7, new RandomLookAroundGoal(this));

        this.targetSelector.addGoal(1, new NearestAttackableTargetGoal<>(this, Cow.class, true));
        this.targetSelector.addGoal(2, new HurtByTargetGoal(this));
    }

    /** Waits for the take_off animation to finish before entering the soaring phase. */
    private class ArpyTakeoffGoal extends TakeoffGoal {
        @Override
        public boolean canUse() {
            // Launch immediately to engage a target instead of waiting out the ground rest.
            LivingEntity target = getTarget();
            boolean engage = !isFlying() && !isTakingOff() && !isLanding()
                    && target != null && target.isAlive();
            return super.canUse() || engage;
        }

        @Override
        protected boolean shouldCompleteTakeoff() {
            return !animator.isPlaying("take_off");
        }
    }

    /**
     * Aerial dive-bomb attack. Repositions to an attack altitude above the target, dives in
     * {@code dive_attack} (talons + bite), strikes on contact, then pulls out in
     * {@code dive_attack_return} — climbing back up <em>without touching the ground</em> to
     * repeat from a fresh angle. Uses direct velocity control (navigation stopped) so the dive
     * trajectory is precise; {@code fly_sprint_angry} plays on the reposition/climb legs by way
     * of the {@code isAggressive + isFlyingMoving} conditions.
     */
    private class DiveAttackGoal extends Goal {
        private enum Phase { REPOSITION, ALIGN, DIVE, PULLUP }

        private static final double ATTACK_ALTITUDE = 8.0;   // blocks above the target to dive from
        private static final double REPOS_RADIUS = 9.0;      // horizontal offset → a farther, angled dive
        private static final double CRUISE_SPEED = 0.40;
        private static final double ALIGN_SPEED = 0.18;      // gentle drift while turning to face the target
        private static final double ALIGN_YAW_THRESHOLD = 22.0; // commit to the dive once facing within this
        private static final double DIVE_SPEED = 0.64;
        private static final double CLIMB_SPEED = 0.42;
        private static final double STRIKE_RANGE = 2.3;      // talons/beak reach
        private static final double PULLUP_CLEARANCE = 1.6;  // never sink below this above ground
        private static final int MAX_DIVE_TICKS = 45;        // safety: force pull-up if the dive drags

        private Phase phase = Phase.REPOSITION;
        private double reposX, reposY, reposZ;
        private boolean struck;
        private int diveTicks;

        DiveAttackGoal() {
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            LivingEntity t = getTarget();
            return t != null && t.isAlive() && isFlying() && !isTakingOff() && !isLanding();
        }

        @Override
        public boolean canContinueToUse() {
            LivingEntity t = getTarget();
            return t != null && t.isAlive() && isFlying() && !isLanding();
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void start() {
            getNavigation().stop();
            setAggressive(true);
            setDiving(false);
            this.phase = Phase.REPOSITION;
            this.struck = false;
            pickReposition();
        }

        @Override
        public void stop() {
            setDiving(false);
            setAggressive(false);
            this.phase = Phase.REPOSITION;
            // Don't leave a downward dive velocity dangling if combat ends mid-dive — it could
            // carry the arpy into the ground before wander regains control.
            Vec3 m = getDeltaMovement();
            setDeltaMovement(m.x * 0.5, Math.max(m.y, 0.0), m.z * 0.5);
        }

        @Override
        public void tick() {
            LivingEntity target = getTarget();
            if (target == null) return;
            getLookControl().setLookAt(target, 30.0F, 30.0F);
            switch (this.phase) {
                case REPOSITION -> tickReposition(target);
                case ALIGN -> tickAlign(target);
                case DIVE -> tickDive(target);
                case PULLUP -> tickPullUp(target);
            }
        }

        private void pickReposition() {
            LivingEntity t = getTarget();
            double baseX = t != null ? t.getX() : getX();
            double baseY = t != null ? t.getY() : getY();
            double baseZ = t != null ? t.getZ() : getZ();
            double ang = ArpyEntity.this.random.nextDouble() * Math.PI * 2.0;
            this.reposX = baseX + Math.cos(ang) * REPOS_RADIUS;
            this.reposZ = baseZ + Math.sin(ang) * REPOS_RADIUS;
            this.reposY = baseY + ATTACK_ALTITUDE;
        }

        private void tickReposition(@NotNull LivingEntity target) {
            steerToward(this.reposX, this.reposY, this.reposZ, CRUISE_SPEED, 0.25);
            double dx = this.reposX - getX();
            double dz = this.reposZ - getZ();
            boolean inPlace = dx * dx + dz * dz < 4.0;
            boolean highEnough = getY() >= target.getY() + ATTACK_ALTITUDE * 0.7;
            if (inPlace && highEnough) {
                this.phase = Phase.ALIGN;
            }
        }

        /** Turn to face the target in normal (angry) flight pose before committing to the dive:
         * a gentle forward drift keeps fly_sprint_angry on (a full hover would drop to the neutral
         * idle_fly pose), and {@code isDiving} stays false until already pointed at the target — so
         * the dive pose only appears for the actual fall, not for the mid-air pivot. */
        private void tickAlign(@NotNull LivingEntity target) {
            double dx = target.getX() - getX();
            double dz = target.getZ() - getZ();
            faceHeading(dx, dz);

            float yawRad = (float) Math.toRadians(getYRot());
            double dy = Mth.clamp(this.reposY - getY(), -1.0, 1.0);
            Vec3 desired = new Vec3(-Math.sin(yawRad) * ALIGN_SPEED, dy * 0.1, Math.cos(yawRad) * ALIGN_SPEED);
            Vec3 cur = getDeltaMovement();
            setDeltaMovement(cur.add(desired.subtract(cur).scale(0.25)));

            float targetYaw = (float) (Mth.atan2(dz, dx) * (180.0 / Math.PI)) - 90.0F;
            if (Math.abs(Mth.wrapDegrees(targetYaw - getYRot())) < ALIGN_YAW_THRESHOLD) {
                this.phase = Phase.DIVE;
                this.struck = false;
                this.diveTicks = 0;
                setDiving(true);
            }
        }

        private void tickDive(@NotNull LivingEntity target) {
            this.diveTicks++;
            Vec3 aim = target.position().add(0.0, target.getBbHeight() * 0.6, 0.0);
            steerToward(aim.x, aim.y, aim.z, DIVE_SPEED, 0.5);

            // Damage is applied by dive_attack's HitWindow (see initAnimations), independently of
            // this goal — this flag only decides when to pull out of the dive. Same range as the
            // HitWindow's sphere, so in practice it lines up with the actual hit.
            if (!this.struck && distanceToSqr(target) <= STRIKE_RANGE * STRIKE_RANGE) {
                this.struck = true;
            }

            double groundY = level().getHeight(Heightmap.Types.MOTION_BLOCKING, (int) getX(), (int) getZ());
            boolean tooLow = getY() - groundY < PULLUP_CLEARANCE;
            boolean reachedTarget = getY() <= target.getY() + 0.5;
            if (this.struck || tooLow || reachedTarget || this.diveTicks > MAX_DIVE_TICKS) {
                this.phase = Phase.PULLUP;
                setDiving(false);
                animator.play(animator.getByName("dive_attack_return"));
            }
        }

        private void tickPullUp(@NotNull LivingEntity target) {
            // Climb up and carry forward past the target, then reposition for the next pass.
            double dx = target.getX() - getX();
            double dz = target.getZ() - getZ();
            double horiz = Math.sqrt(dx * dx + dz * dz);
            double fx = horiz > 0.1 ? dx / horiz : 0.0;
            double fz = horiz > 0.1 ? dz / horiz : 0.0;
            Vec3 desired = new Vec3(fx * CRUISE_SPEED * 0.6, CLIMB_SPEED, fz * CRUISE_SPEED * 0.6);
            Vec3 cur = getDeltaMovement();
            setDeltaMovement(cur.add(desired.subtract(cur).scale(0.3)));
            faceHeading(dx, dz);

            if (getY() >= target.getY() + ATTACK_ALTITUDE * 0.8) {
                pickReposition();
                this.phase = Phase.REPOSITION;
            }
        }

        /** Eases the velocity toward {@code speed} along the direction to (tx,ty,tz) and turns the
         * body to face the horizontal heading (feeds the banking roll in tickRotation). */
        private void steerToward(double tx, double ty, double tz, double speed, double accel) {
            double dx = tx - getX();
            double dy = ty - getY();
            double dz = tz - getZ();
            double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (dist < 1.0E-4) return;
            Vec3 desired = new Vec3(dx / dist * speed, dy / dist * speed, dz / dist * speed);
            Vec3 cur = getDeltaMovement();
            setDeltaMovement(cur.add(desired.subtract(cur).scale(accel)));
            faceHeading(dx, dz);
        }

        private void faceHeading(double dx, double dz) {
            if (dx * dx + dz * dz < 0.01) return;
            float targetYaw = (float) (Mth.atan2(dz, dx) * (180.0 / Math.PI)) - 90.0F;
            float delta = Mth.clamp(Mth.wrapDegrees(targetYaw - getYRot()), -14.0F, 14.0F);
            setYRot(getYRot() + delta);
            ArpyEntity.this.yBodyRot = getYRot();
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

        // Per-animation blend tuning. Ground locomotion swaps fast (responsive); aerial poses are
        // broad and slow-moving, so their crossfades breathe more (soaring feel). take_off commits
        // fast but settles slowly into flight; landing eases out into the glide/ground pose.
        // idle_ground blends IN slower than the rest of the ground family: at touchdown the wings
        // fold from the spread glide pose, and a quick 150ms fold reads as a second landing flare.
        idleGround.blendInMs(300).blendOutMs(150);
        walk.blendInMs(150).blendOutMs(150);
        // Slow blend INTO the glide pose (flap→glide is where a short crossfade freezes a wing
        // mid-stroke and reads as a snap); blend OUT stays quick so starting to flap is energetic.
        idleFly.blendInMs(450).blendOutMs(250);

        // Both fly cycles are authored at the same 1.02s flap; differentiate them by playback
        // rate so the wing tempo tracks the actual air speed: lazy deep strokes holding
        // position, quicker drive when covering ground.
        idleFly.playbackSpeed(0.6F);
        flySprint.playbackSpeed(1.1F);
        flySprintAngry.playbackSpeed(1.1F);
        flySprint.blendInMs(250).blendOutMs(250);
        flySprintAngry.blendInMs(250).blendOutMs(250);
        takeOff.blendInMs(100).blendOutMs(300);
        landing.blendInMs(150).blendOutMs(250);
        diveAttack.blendInMs(100).blendOutMs(250);

        // dive_attack is CYCLE at 20 ticks/loop (tick resets to 0 each restartCycle) and isDiving()
        // can stay true for a variable number of loops depending on approach distance/speed — the
        // strike moment is physics-driven, not a scripted swing frame. Covering the whole tick
        // range with a SPHERE (no facing dependency) re-evaluates proximity every tick for as long
        // as the dive lasts, which is exactly the goal's own physics-driven check, just routed
        // through the shared combat API (debug particles, knockback, hit-once dedup).
        // Anchor is the arpy's own position (no forward offset) — tune with the hitbox debug
        // (/deluxelib debug hitboxes) if the talons should reach a bit ahead of the body instead.
        HitWindow.of(0, 20)
                .shape(AttackShape.sphere(1.9F))
                .anchor(0.0F, 0.0F, 0.0F)
                .damage(4.0F)   // matches ATTACK_DAMAGE in createAttributes() — a literal, same
                                // convention as Spartan/Athenian; doesn't dynamically track the
                                // live attribute the way doHurtTarget() did.
                .knockback(0.6F) // deliberate addition: doHurtTarget's default knockback for this
                                 // mob was effectively zero (no ATTACK_KNOCKBACK configured) — a
                                 // diving strike reads better with a real shove on impact.
                .applyTo(diveAttack);

        // Ground animations — only play when not flying
        idleGround.setPlayCondition(anim ->
                !this.isFlying()
                && this.getDeltaMovement().horizontalDistanceSqr() <= 2.5E-7);

        walk.setPlayCondition(anim ->
                !this.isFlying()
                && this.getDeltaMovement().horizontalDistanceSqr() > 2.5E-7);

        // Fly cycle — uses smoothed speed (isFlyingMoving) to prevent instant flicker between
        // idle_fly and fly_sprint. ~2.5s hold timer before transitioning back to idle_fly.
        // idle_fly intentionally does NOT exclude isLanding(): the landing anim (priority 0)
        // out-renders it while playing, and once that 0.5s anim ends idle_fly covers the rest
        // of the flare descent — without it the model freezes in bind pose until touchdown.
        idleFly.setPlayCondition(anim ->
                this.isFlying()
                && !this.isDiving()
                && !this.isTakingOff()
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
