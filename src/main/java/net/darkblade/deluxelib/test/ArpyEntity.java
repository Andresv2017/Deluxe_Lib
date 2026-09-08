package net.darkblade.deluxelib.test;

import net.darkblade.deluxelib.anim.*;
import net.darkblade.deluxelib.combat.AttackShape;
import net.darkblade.deluxelib.combat.HitWindow;
import net.darkblade.deluxelib.entity.AbstractFlyingEntity;
import net.darkblade.deluxelib.entity.IArmoredEntity;
import net.darkblade.deluxelib.entity.ai.goal.target.FlyingNearestAttackableTargetGoal;
import net.darkblade.deluxelib.entity.possession.PossessionManager;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.*;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.Husk;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.EnumSet;

public class ArpyEntity extends AbstractFlyingEntity implements Animatable<ArpyEntity>, IArmoredEntity, Enemy {

    private static final EntityDataAccessor<Boolean> DATA_IS_DIVING =
            SynchedEntityData.defineId(ArpyEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> IS_ARMORED =
            SynchedEntityData.defineId(ArpyEntity.class, EntityDataSerializers.BOOLEAN);
    /** Entity id of the player currently piloting this arpy, or {@code -1} when free. Synced
     * because the controlling client reads it to decide whether to move its camera here. */
    private static final EntityDataAccessor<Integer> CONTROLLER_ID =
            SynchedEntityData.defineId(ArpyEntity.class, EntityDataSerializers.INT);

    private final MobAnimator<ArpyEntity> animator = new MobAnimator<>(this);

    // -----------------------------------------------------------------------
    // Possession tuning — all ported as-is from the 26.1 owl, where they were tuned in-game.
    // -----------------------------------------------------------------------
    private static final double POSSESSED_SPEED = 0.5;           // cruise flight speed (blocks/tick)
    private static final double POSSESSED_ACCEL = 0.2;           // velocity blend per tick
    private static final double POSSESSED_DIVE_SPEED = 0.95;     // swoop speed during the auto-dive
    private static final double POSSESSED_DIVE_ACCEL = 0.5;      // commits into the dive quickly
    private static final double POSSESSED_DIVE_DOWN_BIAS = 0.7;  // downward tilt added to the aim
    private static final int POSSESSED_ATTACK_TICKS = 16;        // ~one dive_attack swing
    private static final int POSSESSED_RETURN_TICKS = 14;        // auto pull-up after the dive
    private static final double POSSESSED_RETURN_CLIMB = 0.55;   // upward speed during the pull-up
    private static final double POSSESSED_RETURN_FWD = 0.25;     // forward drift while climbing out
    private static final double POSSESSED_RETURN_ACCEL = 0.35;
    private static final double POSSESSED_MAX_RADIUS = 56.0;     // horizontal leash from the body
    private static final double POSSESSED_MAX_CLIMB = 40.0;      // ceiling above the anchor

    /** The piloting player, or {@code null}. Server-side only; never persisted — a possession
     * deliberately does not survive a restart. */
    private @Nullable ServerPlayer controller;
    /** Where the pilot's body stands, i.e. the centre of the leash (see {@link #clampToLeash}). */
    private @Nullable Vec3 possessionAnchor;
    /** Latest movement intent from the controlling client. Only "forward" exists: the flight model
     * is elytra-style, so W is the sole movement key and the mouse does all the steering. */
    private boolean controlForward;
    /** Latest look rotation from the controlling client, sent in the same packet as the input.
     * See {@link #pilotLookVector()} for why these raw fields are the aim, not {@code getXRot()}. */
    private float controlYaw;
    private float controlPitch;
    /** Ticks left in the active dive strike; also gates re-triggering. */
    private int controlAttackCooldown;
    /** Ticks left in the automatic pull-up that follows the dive. */
    private int controlReturnTicks;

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
                .add(Attributes.ATTACK_DAMAGE, 4.0)
                .add(Attributes.FOLLOW_RANGE, 24.0);
    }

    // -----------------------------------------------------------------------
    // Synced data
    // -----------------------------------------------------------------------
    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(DATA_IS_DIVING, false);
        this.entityData.define(IS_ARMORED, false);
        this.entityData.define(CONTROLLER_ID, -1);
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
    // Possession — public surface (read by the client and by the network packets)
    // -----------------------------------------------------------------------

    /** True while a player is piloting this arpy (any side — reads the synced controller id). */
    public boolean isPossessed() { return this.entityData.get(CONTROLLER_ID) != -1; }

    /** Entity id of the controlling player, or {@code -1}. The controlling client uses this to
     * decide whether to move its camera onto this arpy. */
    public int getControllerId() { return this.entityData.get(CONTROLLER_ID); }

    /** Server-side: adopt the controller's latest movement intent and look direction (from
     * {@code ArpyInputServerPacket}). */
    public void setControlState(boolean forward, float yaw, float pitch) {
        this.controlForward = forward;
        this.controlYaw = yaw;
        this.controlPitch = pitch;
    }

    /**
     * Server-side: fire the arpy's own strike on the controller's left click.
     *
     * <p>This is deliberately NOT a generic melee swing. All it does is raise {@code isDiving()} for
     * one swing's worth of ticks, which plays {@code dive_attack} — and that animation already
     * carries the real combat through its {@link HitWindow} (damage, knockback, hit-once dedup),
     * the exact same path {@code DiveAttackGoal} uses. The active window doubles as the re-trigger
     * cooldown; {@link PossessionGoal#tick()} turns it into an auto-dive so the strike actually
     * connects, then chains the pull-up.
     */
    public void performControlledAttack() {
        if (this.controlAttackCooldown > 0 || this.controlReturnTicks > 0) {
            return;   // already diving or pulling up
        }
        this.controlAttackCooldown = POSSESSED_ATTACK_TICKS;
        this.setDiving(true);
    }

    /** Right-click starts a possession, if this arpy is free and the player isn't already piloting
     * another one. There is no item gate and no ownership — this is the minimal port. */
    @Override
    protected @NotNull InteractionResult mobInteract(@NotNull Player player, @NotNull InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND || !this.isAlive() || this.isPossessed()) {
            return InteractionResult.PASS;
        }
        if (this.level().isClientSide()) {
            // Both gates checked above (alive, not possessed) are synced, so the client can answer
            // on its own. PossessionManager is server-only, so the "already piloting another arpy"
            // case falls through to a harmless arm swing.
            return InteractionResult.SUCCESS;
        }
        if (!(player instanceof ServerPlayer serverPlayer) || PossessionManager.isPossessing(player)) {
            return InteractionResult.PASS;
        }
        this.startPossession(serverPlayer);
        return InteractionResult.CONSUME;   // the client half already returned SUCCESS for the swing
    }

    private void startPossession(@NotNull ServerPlayer player) {
        this.controller = player;
        this.entityData.set(CONTROLLER_ID, player.getId());
        this.possessionAnchor = player.position();
        this.controlForward = false;
        this.controlYaw = player.getYRot();
        this.controlPitch = player.getXRot();
        this.controlAttackCooldown = 0;
        this.controlReturnTicks = 0;
        PossessionManager.begin(player, this);
        // The airborne setup and per-tick control live in PossessionGoal (priority 0, MOVE+LOOK),
        // which the goal selector starts as soon as isPossessed() flips true. Driving movement from
        // a goal with AI ON is what lets travel() actually apply the velocity we set each tick —
        // setNoAi(true) disables that path entirely, which is the trap this hit in 26.1.
    }

    /** Ends a live possession and hands the arpy back to its normal hostile AI. Safe to call when
     * the controller has already gone (logout/death). */
    public void stopPossession() {
        ServerPlayer player = this.controller;
        this.controller = null;
        this.entityData.set(CONTROLLER_ID, -1);
        this.possessionAnchor = null;
        this.controlForward = false;
        this.controlAttackCooldown = 0;
        this.controlReturnTicks = 0;
        this.setDiving(false);
        if (player != null) {
            PossessionManager.end(player);
        }
        if (!this.isAlive()) {
            return;     // dying arpy: leave the corpse to the base death handling
        }
        // Hand back to the flight goals in a clean airborne state rather than dropping out of the
        // sky: startAirborne() restores fly navigation, noGravity and the flight timers, so the
        // normal wander/land cycle picks up from here. The target selector re-acquires on its own —
        // by design, the arpy goes straight back to being hostile.
        this.setTarget(null);
        this.setDeltaMovement(Vec3.ZERO);
        this.startAirborne();
    }

    /**
     * The pilot's raw 3D aim (unit vector), computed from {@link #controlYaw}/{@link #controlPitch}
     * rather than from this entity's own {@code getXRot()}/{@code getYRot()}.
     *
     * <p>Reason: vanilla's default {@code LookControl.tick()} runs every tick from {@code Mob.aiStep()},
     * right after the goal selector — so right after {@link PossessionGoal#tick()} sets {@code xRot} —
     * and resets {@code xRot} back toward 0 whenever nothing has actively called {@code lookAt(...)},
     * which nothing does here. {@code getViewVector()} therefore reports a permanently level pitch
     * while possessed. Reading the raw control fields instead keeps aim and flight in agreement.
     */
    private @NotNull Vec3 pilotLookVector() {
        float yawRad = this.controlYaw * ((float) Math.PI / 180.0F);
        float pitchRad = this.controlPitch * ((float) Math.PI / 180.0F);
        float cosP = Mth.cos(pitchRad);
        return new Vec3(-Mth.sin(yawRad) * cosP, -Mth.sin(pitchRad), Mth.cos(yawRad) * cosP);
    }

    /** Keeps the flight inside the client's entity-tracking range: strips the outward part of the
     * velocity past {@link #POSSESSED_MAX_RADIUS} horizontally, and blocks climbing past
     * {@link #POSSESSED_MAX_CLIMB} above the anchor. Inside the leash it is a no-op. */
    private @NotNull Vec3 clampToLeash(@NotNull Vec3 vel) {
        if (this.possessionAnchor == null) {
            return vel;
        }
        double dx = this.getX() - this.possessionAnchor.x;
        double dz = this.getZ() - this.possessionAnchor.z;
        double distSq = dx * dx + dz * dz;
        if (distSq > POSSESSED_MAX_RADIUS * POSSESSED_MAX_RADIUS) {
            double dist = Math.sqrt(distSq);
            double ox = dx / dist;
            double oz = dz / dist;
            double radial = vel.x * ox + vel.z * oz;
            if (radial > 0.0) {
                vel = new Vec3(vel.x - ox * radial, vel.y, vel.z - oz * radial);
            }
        }
        if (this.getY() > this.possessionAnchor.y + POSSESSED_MAX_CLIMB && vel.y > 0.0) {
            vel = new Vec3(vel.x, 0.0, vel.z);
        }
        return vel;
    }

    @Override
    public void die(@NotNull DamageSource source) {
        // Release the controller before the corpse logic runs, or the player stays flagged as
        // possessing and their body stays invulnerable forever with no arpy left to end it.
        if (!this.level().isClientSide() && this.controller != null) {
            PossessionManager.end(this.controller);
            this.controller = null;
            this.entityData.set(CONTROLLER_ID, -1);
            this.possessionAnchor = null;
        }
        super.die(source);
    }

    @Override
    public void remove(@NotNull RemovalReason reason) {
        // Same safety net for non-death removal (chunk unload, discard).
        if (!this.level().isClientSide() && this.controller != null) {
            PossessionManager.end(this.controller);
            this.controller = null;
        }
        super.remove(reason);
    }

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

    @Override
    protected double getLandingApproachAltitude() { return 0.45; }

    /** The authored take_off animation owns the pose — no physics nose-up on top of it. */
    @Override
    protected boolean applyTiltDuringTakeoff() { return false; }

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
        // Registered FIRST at priority 0 on purpose: with equal priority the goal selector resolves
        // in registration order, so PossessionGoal wins the MOVE flag over FloatGoal (which also
        // claims MOVE, though only in water).
        this.goalSelector.addGoal(0, new PossessionGoal());
        this.goalSelector.addGoal(0, new FloatGoal(this));

        this.goalSelector.addGoal(1, new ArpyTakeoffGoal());
        this.goalSelector.addGoal(2, new DiveAttackGoal());
        this.goalSelector.addGoal(3, new FlightWanderGoal());
        this.goalSelector.addGoal(4, new ArpyLandingGoal());

        WaterAvoidingRandomStrollGoal groundStroll = new WaterAvoidingRandomStrollGoal(this, 0.8);
        groundStroll.setInterval(25);
        this.goalSelector.addGoal(5, groundStroll);
        this.goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 8.0F));
        this.goalSelector.addGoal(7, new RandomLookAroundGoal(this));

        this.targetSelector.addGoal(1, new FlyingNearestAttackableTargetGoal<>(this, Cow.class, true, 20.0));
        this.targetSelector.addGoal(2, new HurtByTargetGoal(this));
    }

    /**
     * Drives the arpy while a player pilots it. Runs as an exclusive MOVE+LOOK goal at priority 0
     * with AI on — driving movement from a goal (rather than from {@code tick()} with
     * {@code setNoAi(true)}) is what makes {@code travel()} actually apply the velocity and rotation
     * set each tick. Mirrors the controller's aim onto the arpy (the arpy IS the camera) and turns
     * W into flight, elytra-style: the only movement key, all steering is the mouse.
     */
    private class PossessionGoal extends Goal {
        PossessionGoal() {
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            return isPossessed();
        }

        @Override
        public boolean canContinueToUse() {
            return isPossessed();
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void start() {
            getNavigation().stop();
            startAirborne();
            setTakingOff(false);
            setLanding(false);
            setDiving(false);
            setAggressive(false);
            setTarget(null);
            if (onGround()) {
                setDeltaMovement(0.0, 0.3, 0.0);   // little hop so it lifts clear of the ground
            }
        }

        @Override
        public void stop() {
            setDiving(false);
        }

        @Override
        public void tick() {
            // The session has no timer — it runs until the pilot presses the toggle key. These are
            // the involuntary exits: controller gone (logout, death, dimension change). The arpy's
            // own death/removal is covered by die()/remove().
            ServerPlayer player = ArpyEntity.this.controller;
            if (player == null || player.isRemoved() || !player.isAlive() || player.level() != level()) {
                stopPossession();
                return;
            }
            // The target selector keeps running while we hold MOVE+LOOK (its goals use the TARGET
            // flag, which doesn't clash), so drop anything it picks — the arpy must not fight its
            // own pilot for control. Clearing only the target is enough here; we're not trying to
            // make hostiles forget the arpy, only to stop it acting on its own.
            if (getTarget() != null) {
                setTarget(null);
            }

            // Attack state machine: DIVE -> automatic RETURN pull-up -> free control.
            if (ArpyEntity.this.controlAttackCooldown > 0) {
                if (--ArpyEntity.this.controlAttackCooldown == 0) {
                    setDiving(false);   // ends the dive_attack swing and its HitWindow
                    ArpyEntity.this.controlReturnTicks = POSSESSED_RETURN_TICKS;
                    animator.play(animator.getByName("dive_attack_return"));
                }
            } else if (ArpyEntity.this.controlReturnTicks > 0) {
                ArpyEntity.this.controlReturnTicks--;
            }

            // Aim comes straight from the controlling client (sent with the input packet), not from
            // the server player's rotation — that isn't reliably synced while the camera is the arpy.
            float yaw = ArpyEntity.this.controlYaw;
            float pitch = ArpyEntity.this.controlPitch;
            setYRot(yaw);
            setXRot(pitch);
            ArpyEntity.this.yHeadRot = yaw;
            ArpyEntity.this.yBodyRot = yaw;

            // See pilotLookVector() for why this is computed from the raw control fields rather
            // than read back off getXRot()/getYRot() right after setting them above.
            Vec3 look = pilotLookVector();

            Vec3 desired;
            double accel;
            if (ArpyEntity.this.controlAttackCooldown > 0) {
                // Auto-dive: while the strike is active the arpy commits to a fast downward-biased
                // swoop (the dive move itself — no W needed), still steerable by the aim. This is
                // what carries it onto the target so the dive_attack HitWindow lands.
                desired = new Vec3(look.x, look.y - POSSESSED_DIVE_DOWN_BIAS, look.z)
                        .normalize().scale(POSSESSED_DIVE_SPEED);
                accel = POSSESSED_DIVE_ACCEL;
            } else if (ArpyEntity.this.controlReturnTicks > 0) {
                // Automatic pull-up: climb back out with a little forward drift along the aim's
                // heading. Pitch is dropped on purpose — the climb speed is its own term.
                Vec3 horiz = new Vec3(look.x, 0.0, look.z);
                Vec3 horizDir = horiz.lengthSqr() > 1.0E-6 ? horiz.normalize() : new Vec3(0.0, 0.0, 1.0);
                desired = new Vec3(horizDir.x * POSSESSED_RETURN_FWD, POSSESSED_RETURN_CLIMB,
                        horizDir.z * POSSESSED_RETURN_FWD);
                accel = POSSESSED_RETURN_ACCEL;
            } else {
                // Elytra-style cruise: W thrusts along the 3D look direction, nothing else moves.
                double thrust = ArpyEntity.this.controlForward ? 1.0 : 0.0;
                desired = look.scale(thrust * POSSESSED_SPEED);
                accel = POSSESSED_ACCEL;
            }

            Vec3 current = getDeltaMovement();
            Vec3 next = current.add(desired.subtract(current).scale(accel));
            setDeltaMovement(clampToLeash(next));
        }
    }

    /** Waits for the take_off animation to finish before entering the soaring phase. */
    private class ArpyTakeoffGoal extends TakeoffGoal {
        @Override
        public boolean canUse() {
            // The !isPossessed() gate is NOT redundant: the base TakeoffGoal declares no flags on
            // purpose ("does not block ground walking goals"), so nothing stops it running in
            // parallel with PossessionGoal and calling beginTakeoff() underneath the pilot.
            if (isPossessed()) {
                return false;
            }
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
            return !isPossessed()   // priority 0 already blocks us, but be explicit
                    && t != null && t.isAlive() && isFlying() && !isTakingOff() && !isLanding();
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


    private class ArpyLandingGoal extends LandingGoal {
        @Override
        protected boolean shouldCompleteLanding() {
            return super.shouldCompleteLanding();
        }
    }

    // -----------------------------------------------------------------------
    // Animatable
    // -----------------------------------------------------------------------
    @Override
    public @NotNull MobAnimator<ArpyEntity> animator() {
        return this.animator;
    }

    @Override
    public void registerAnimations() {
        StandardAnimation idleGround = new StandardAnimation("idle_ground",
                new AnimSource(() -> ArpyAnimation.idle_ground), Loop.REPEATING, 0, 3, 1.0F);
        StandardAnimation walk = new StandardAnimation("walk",
                new AnimSource(() -> ArpyAnimation.walk), Loop.REPEATING, 0, 2, 1.0F);
        StandardAnimation takeOff = new StandardAnimation("take_off",
                new AnimSource(() -> ArpyAnimation.take_off), Loop.PLAY_ONCE, 0, 0, 1.5F);
        StandardAnimation idleFly = new StandardAnimation("idle_fly",
                new AnimSource(() -> ArpyAnimation.idle_fly), Loop.REPEATING, 0, 3, 1.0528F);
        StandardAnimation flySprint = new StandardAnimation("fly_sprint",
                new AnimSource(() -> ArpyAnimation.fly_sprint), Loop.REPEATING, 0, 2, 1.0085F);
        StandardAnimation flySprintAngry = new StandardAnimation("fly_sprint_angry",
                new AnimSource(() -> ArpyAnimation.fly_sprint_angry), Loop.REPEATING, 0, 1, 1.0248F);
        StandardAnimation diveAttack = new StandardAnimation("dive_attack",
                new AnimSource(() -> ArpyAnimation.dive_attack), Loop.REPEATING, 0, 0, 1.0417F);
        StandardAnimation diveReturn = new StandardAnimation("dive_attack_return",
                new AnimSource(() -> ArpyAnimation.dive_attack_return), Loop.PLAY_ONCE, 0, 0, 0.5F);
        StandardAnimation landing = new StandardAnimation("landing",
                new AnimSource(() -> ArpyAnimation.landing), Loop.PLAY_ONCE, 0, 0, 0.5F);
        StandardAnimation deathGround = new StandardAnimation("death_ground",
                new AnimSource(() -> ArpyAnimation.death_ground), Loop.PLAY_ONCE, 0, 0, 2.375F);
        StandardAnimation deathGround2 = new StandardAnimation("death_ground2",
                new AnimSource(() -> ArpyAnimation.death_ground2), Loop.PLAY_ONCE, 0, 0, 2.4167F);
        StandardAnimation deathFalling = new StandardAnimation("death_falling",
                new AnimSource(() -> ArpyAnimation.death_falling), Loop.REPEATING, 0, 0, 1.0526F);
        StandardAnimation hitGround = new StandardAnimation("hit_ground",
                new AnimSource(() -> ArpyAnimation.hit_ground), Loop.PLAY_ONCE, 0, 0, 1.5228F);

        // Per-animation blend tuning. Ground locomotion swaps fast (responsive); aerial poses are
        // broad and slow-moving, so their crossfades breathe more (soaring feel). take_off commits
        // fast but settles slowly into flight; landing eases out into the glide/ground pose.
        // idle_ground blends IN slower than the rest of the ground family: at touchdown the wings
        // fold from the spread glide pose, and a quick 150ms fold reads as a second landing flare.
        idleGround.blendInMs(300).blendOutMs(150);
        walk.blendInMs(150).blendOutMs(150);
        // Slow blend INTO the glide pose (flap→glide is where a short crossfade freezes a wing
        // mid-stroke and reads as a snap); blend OUT stays quick so starting to flap is energetic.
        idleFly.blendInMs(350).blendOutMs(250);

        // idle_fly's hover tempo is now authored into the keyframes themselves — play it at 1:1
        // (the old 0.6 slowdown was compensation for the previous, faster authoring; applied to
        // the re-authored cycle it made the hover crawl). The travel flaps keep a small boost so
        // the wing tempo still tracks air speed.
        flySprint.playbackSpeed(1.2F);
        flySprintAngry.playbackSpeed(1.2F);
        flySprint.blendInMs(250).blendOutMs(250);
        flySprintAngry.blendInMs(250).blendOutMs(250);
        takeOff.blendInMs(100).blendOutMs(300);
        landing.blendInMs(150).blendOutMs(250);
        diveAttack.blendInMs(100).blendOutMs(250);
        deathGround.blendInMs(150);
        deathGround2.blendInMs(150);
        deathFalling.blendInMs(200);
        // Short blend: the fall→impact cut IS the impact — a long crossfade softens it away.
        hitGround.blendInMs(100);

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

        // Death variant selection (conditions are consulted only at the moment of death):
        // grounded → one of the two ground variants at random; airborne → death_falling loops
        // while the corpse drops (die() clears noGravity), then chains into hit_ground on landing.
        deathGround.setPlayCondition(anim -> !this.isFlying());
        deathGround2.setPlayCondition(anim -> !this.isFlying());
        deathFalling.setPlayCondition(anim -> this.isFlying());

        this.animator.register(idleGround, walk, takeOff, idleFly, flySprint,
                flySprintAngry, diveAttack, diveReturn, landing);
        this.animator.registerDeath(deathGround, deathGround2);
        this.animator.registerFallingDeath(deathFalling, hitGround);
    }
}
