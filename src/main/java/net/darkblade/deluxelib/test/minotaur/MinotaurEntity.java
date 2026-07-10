package net.darkblade.deluxelib.test.minotaur;

import net.darkblade.deluxelib.anim.AnimData;
import net.darkblade.deluxelib.anim.IAnimateable;
import net.darkblade.deluxelib.anim.Loop;
import net.darkblade.deluxelib.anim.MobAnimator;
import net.darkblade.deluxelib.anim.SimpleAnimation;
import net.darkblade.deluxelib.combat.AttackShape;
import net.darkblade.deluxelib.combat.HitWindow;
import net.darkblade.deluxelib.entity.ai.automaton.Automaton;
import net.darkblade.deluxelib.entity.ai.automaton.behavior.BehaviorContext;
import net.darkblade.deluxelib.entity.ai.automaton.goal.StateMachineGoal;
import net.darkblade.deluxelib.entity.ai.automaton.target.impl.CompositeTargeting;
import net.darkblade.deluxelib.entity.ai.automaton.target.impl.HurtByAttackerTargeting;
import net.darkblade.deluxelib.entity.ai.automaton.target.impl.NearestEntityTargeting;
import net.darkblade.deluxelib.entity.ai.pathing.DirectionalMoveControl;
import net.darkblade.deluxelib.entity.ai.rotation.SmoothBodyRotationControl;
import net.darkblade.deluxelib.test.minotaur.behavior.ChargeHitBehavior;
import net.darkblade.deluxelib.test.minotaur.behavior.ChargeRunBehavior;
import net.darkblade.deluxelib.test.minotaur.behavior.ChargeStunBehavior;
import net.darkblade.deluxelib.test.minotaur.behavior.ChargeWindupBehavior;
import net.darkblade.deluxelib.test.minotaur.behavior.ChaseBehavior;
import net.darkblade.deluxelib.test.minotaur.behavior.CombatIdleBehavior;
import net.darkblade.deluxelib.test.minotaur.behavior.IdleBehavior;
import net.darkblade.deluxelib.test.minotaur.behavior.MeleeAttackBehavior;
import net.darkblade.deluxelib.test.minotaur.behavior.SpottedBehavior;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Mini-boss minotauro: esqueleto de cableado del sistema Automaton + MobAnimator.
 *
 * <p>La IA vive completa en el FSM ({@link MinotaurState} → behaviors); las animaciones
 * están registradas con sus duraciones y HitWindows pero SIN definiciones de keyframes
 * todavía (ver TODO en {@link #initAnimations()}). No registrar en TestRegistry ni
 * conectar renderer hasta tener las animaciones de Blockbench.</p>
 */
public class MinotaurEntity extends Monster implements IAnimateable<MinotaurEntity> {

    /** Estado del FSM syncado al cliente (para renderer/debug; la lógica es server-side). */
    private static final EntityDataAccessor<Integer> CURRENT_STATE =
            SynchedEntityData.defineId(MinotaurEntity.class, EntityDataSerializers.INT);

    private final MobAnimator<MinotaurEntity> animator;

    private Automaton<MinotaurEntity, MinotaurState> automaton;

    public MinotaurEntity(EntityType<? extends MinotaurEntity> type, Level level) {
        super(type, level);
        this.animator = new MobAnimator<>(this);
        this.moveControl = new DirectionalMoveControl<>(this).setTurnSpeed(6.0F).setCombatTurnSpeed(40.0F);
        this.bodyRotationControl = new SmoothBodyRotationControl<>(this);
        this.setMaxUpStep(1.0F);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 120.0)
                .add(Attributes.MOVEMENT_SPEED, 0.25)
                .add(Attributes.ATTACK_DAMAGE, 9.0)
                .add(Attributes.ARMOR, 8.0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.8)
                .add(Attributes.FOLLOW_RANGE, 32.0);
    }

    // ------------------------------------------------------------------
    // FSM
    // ------------------------------------------------------------------

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));

        this.automaton = buildAutomaton();
        this.goalSelector.addGoal(1, new StateMachineGoal<>(this, this.automaton));
        // Sin target goals vanilla: la adquisición de objetivo la hace el Targeting del automaton
    }

    private Automaton<MinotaurEntity, MinotaurState> buildAutomaton() {
        return Automaton.<MinotaurEntity, MinotaurState>builder(MinotaurState.IDLE)
                .register(MinotaurState.IDLE, new IdleBehavior())
                .register(MinotaurState.SPOTTED, new SpottedBehavior())
                .register(MinotaurState.CHASE, new ChaseBehavior())
                .register(MinotaurState.COMBAT_IDLE, new CombatIdleBehavior())
                // Combo horizontal: A encadena a B (75%) si el objetivo sigue en rango
                .register(MinotaurState.ATTACK_HORIZONTAL_1,
                        new MeleeAttackBehavior("attack_horizontal_1", 15, 6, MinotaurState.ATTACK_HORIZONTAL_2, 0.75F))
                .register(MinotaurState.ATTACK_HORIZONTAL_2,
                        new MeleeAttackBehavior("attack_horizontal_2", 15, 4))
                .register(MinotaurState.ATTACK_VERTICAL,
                        new MeleeAttackBehavior("attack_vertical", 35, 16))
                .register(MinotaurState.ATTACK_PUSH,
                        new MeleeAttackBehavior("attack_push", 12, 3))
                .register(MinotaurState.CHARGE_WINDUP, new ChargeWindupBehavior())
                .register(MinotaurState.CHARGE_RUN, new ChargeRunBehavior())
                .register(MinotaurState.CHARGE_HIT, new ChargeHitBehavior())
                .register(MinotaurState.CHARGE_STUN, new ChargeStunBehavior())

                // Target muerto/perdido → volver al reposo, desde cualquier estado que lo permita
                .globalRule((entity, ctx, currentStateId) -> {
                    final LivingEntity target = entity.getTarget();
                    if ((target == null || !target.isAlive()) && currentStateId != MinotaurState.IDLE.id()) {
                        return MinotaurState.IDLE.id();
                    }
                    return null;
                })

                // Saliendo del stun siempre pasa por la guardia: nunca ataca directo mareado
                .blockTransitions(MinotaurState.CHARGE_STUN,
                        MinotaurState.ATTACK_HORIZONTAL_1, MinotaurState.ATTACK_HORIZONTAL_2,
                        MinotaurState.ATTACK_VERTICAL, MinotaurState.ATTACK_PUSH,
                        MinotaurState.CHARGE_WINDUP)

                // Adquisición de objetivo: jugador cercano (con línea de visión) o quien lo golpee
                .targeting(new CompositeTargeting<MinotaurEntity>(
                        new NearestEntityTargeting<>(Player.class, 20.0, 10, true,
                                p -> !p.isCreative() && !p.isSpectator()),
                        new HurtByAttackerTargeting<>(400)
                ))
                .build();
    }

    /**
     * Selección de ataque compartida por CHASE y COMBAT_IDLE. Devuelve null si
     * nada es viable (cooldowns / rango) y hay que seguir persiguiendo o guardando.
     */
    @Nullable
    public MinotaurState pickAttack(BehaviorContext ctx) {
        final LivingEntity target = getTarget();
        if (target == null || !target.isAlive()) {
            return null;
        }

        final long now = level().getGameTime();
        final double distance = distanceTo(target);

        // Embestida: objetivo lejos y cooldown listo
        if (distance >= MinotaurCtx.CHARGE_MIN_RANGE && now >= ctx.get(MinotaurCtx.NEXT_CHARGE_TIME)) {
            return MinotaurState.CHARGE_WINDUP;
        }

        if (now < ctx.get(MinotaurCtx.NEXT_MELEE_TIME)) {
            return null;
        }

        // Empuje reactivo cuando lo tienen encima
        if (distance <= MinotaurCtx.PUSH_RANGE && getRandom().nextFloat() < 0.35F) {
            return MinotaurState.ATTACK_PUSH;
        }

        if (distance <= MinotaurCtx.MELEE_RANGE) {
            return getRandom().nextFloat() < 0.3F
                    ? MinotaurState.ATTACK_VERTICAL
                    : MinotaurState.ATTACK_HORIZONTAL_1;
        }

        return null;
    }

    // ------------------------------------------------------------------
    // Sync de estado al cliente + reenvío de eventos al FSM
    // ------------------------------------------------------------------

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.getEntityData().define(CURRENT_STATE, MinotaurState.IDLE.id());
    }

    @Override
    public void tick() {
        super.tick();
        if (!level().isClientSide && this.automaton != null) {
            this.getEntityData().set(CURRENT_STATE, this.automaton.currentStateId());
        }
    }

    /** Estado actual server-side (fuente de verdad para play conditions y behaviors). */
    public MinotaurState serverState() {
        if (this.automaton == null) {
            return MinotaurState.IDLE;
        }
        final MinotaurState state = this.automaton.currentState();
        return state != null ? state : MinotaurState.IDLE;
    }

    /** Estado syncado, legible en cliente (renderer, debug). */
    public MinotaurState syncedState() {
        final int id = this.getEntityData().get(CURRENT_STATE);
        for (MinotaurState state : MinotaurState.values()) {
            if (state.id() == id) {
                return state;
            }
        }
        return MinotaurState.IDLE;
    }

    public Automaton<MinotaurEntity, MinotaurState> getAutomaton() {
        return this.automaton;
    }

    @Override
    public boolean hurt(@NotNull DamageSource source, float amount) {
        final boolean wasHurt = super.hurt(source, amount);

        if (wasHurt && !level().isClientSide && this.automaton != null) {
            this.automaton.onDamaged(this, source, amount);

            // Flinch de hurt solo fuera de los swings (super armor durante ataques/embestida)
            final MinotaurState state = serverState();
            if (state == MinotaurState.IDLE || state == MinotaurState.CHASE
                    || state == MinotaurState.COMBAT_IDLE || state == MinotaurState.CHARGE_STUN) {
                this.animator.play(this.animator.getByName("hurt"));
            }
        }

        return wasHurt;
    }

    @Override
    public void die(@NotNull DamageSource damageSource) {
        if (!level().isClientSide && this.automaton != null) {
            this.automaton.onDeath(this);
        }
        super.die(damageSource);
        this.animator.play(this.animator.getByName("death"));
    }

    @Override
    protected void tickDeath() {
        // La animación de muerte dura 40 ticks (vanilla remueve a los 20): caída de
        // rodillas + desplome + último suspiro antes del desvanecimiento y el loot
        ++this.deathTime;
        if (this.deathTime >= 40 && !this.level().isClientSide() && !this.isRemoved()) {
            this.level().broadcastEntityEvent(this, (byte) 60);
            this.remove(RemovalReason.KILLED);
        }
    }

    @Override
    public void setTarget(@Nullable LivingEntity target) {
        final LivingEntity previous = getTarget();
        super.setTarget(target);

        if (!level().isClientSide && this.automaton != null) {
            this.automaton.onTargetChanged(this, previous, target);
        }
    }

    // ------------------------------------------------------------------
    // Animaciones
    // ------------------------------------------------------------------

    @Override
    public @NotNull MobAnimator<MinotaurEntity> getAnimator() {
        return this.animator;
    }

    @Override
    public void initAnimations() {
        // TODO(Blockbench): aún no existen los keyframes. Reemplazar cada `() -> null`
        //  por su definición real (p.ej. () -> MinotaurAnimation.IDLE) cuando estén.
        //  Con suppliers null el servidor funciona completo (FSM, HitWindows, sync),
        //  pero el cliente no puede renderizarlas: no conectar el modelo/renderer aún.

        // --- Bloque 1: locomoción (loops, arrancan solos por play condition) ---
        SimpleAnimation idle       = new SimpleAnimation("idle",        new AnimData(() -> null), Loop.CYCLE, 0, 3, 2.5F);
        SimpleAnimation walk       = new SimpleAnimation("walk",        new AnimData(() -> null), Loop.CYCLE, 0, 2, 1.2F);
        SimpleAnimation run        = new SimpleAnimation("run",         new AnimData(() -> null), Loop.CYCLE, 0, 1, 0.6F);
        SimpleAnimation combatIdle = new SimpleAnimation("combat_idle", new AnimData(() -> null), Loop.CYCLE, 0, 1, 1.5F);
        SimpleAnimation chargeLoop = new SimpleAnimation("charge_loop", new AnimData(() -> null), Loop.CYCLE, 0, 1, 0.5F);

        // --- Bloque 2: reacciones ---
        SimpleAnimation hurt  = new SimpleAnimation("hurt",  new AnimData(() -> null), Loop.ONCE, 0, 0, 0.3F);
        SimpleAnimation death = new SimpleAnimation("death", new AnimData(() -> null), Loop.ONCE, 0, 0, 2.0F);

        // --- Bloques 3 y 4: one-shots disparados por los behaviors en onEnter ---
        SimpleAnimation spotted     = new SimpleAnimation("target_spotted",      new AnimData(() -> null), Loop.ONCE, 0, 0, 1.0F);
        SimpleAnimation horizontal1 = new SimpleAnimation("attack_horizontal_1", new AnimData(() -> null), Loop.ONCE, 0, 0, 0.75F);
        SimpleAnimation horizontal2 = new SimpleAnimation("attack_horizontal_2", new AnimData(() -> null), Loop.ONCE, 0, 0, 0.75F);
        SimpleAnimation vertical    = new SimpleAnimation("attack_vertical",     new AnimData(() -> null), Loop.ONCE, 0, 0, 1.75F);
        SimpleAnimation push        = new SimpleAnimation("attack_push",         new AnimData(() -> null), Loop.ONCE, 0, 0, 0.6F);
        SimpleAnimation chargeStart = new SimpleAnimation("charge_start",        new AnimData(() -> null), Loop.ONCE, 0, 0, 0.75F);
        SimpleAnimation chargeHit   = new SimpleAnimation("charge_hit",          new AnimData(() -> null), Loop.ONCE, 0, 0, 0.5F);
        SimpleAnimation chargeStun  = new SimpleAnimation("charge_stun",         new AnimData(() -> null), Loop.ONCE, 0, 0, 2.0F);

        // Blends: locomoción responsiva; ataques comprometen rápido y asientan lento
        idle.blendInMs(150).blendOutMs(150);
        walk.blendInMs(150).blendOutMs(150);
        run.blendInMs(120).blendOutMs(150);
        combatIdle.blendInMs(150).blendOutMs(150);
        horizontal1.blendInMs(200).blendOutMs(300).blockAdditive();
        horizontal2.blendInMs(150).blendOutMs(300).blockAdditive();
        vertical.blendInMs(200).blendOutMs(300).blockAdditive();
        push.blendInMs(120).blendOutMs(200).blockAdditive();

        // --- Ventanas de daño atadas a los ticks de impacto de cada animación ---
        // Valores de arranque: afinar rangos/arcos con /deluxelib debug hitboxes

        // Combo A: barrido derecha → izquierda (impacto ticks 7-10, arco 120°)
        HitWindow.of(7, 10)
                .shape(AttackShape.sector(3.2F, 90.0F))
                .anchor(1.4F, 0.0F, 1.4F)
                .sweepAngle(-60.0F, 60.0F)
                .damage(9.0F)
                .knockback(0.6F)
                .filter(t -> !(t instanceof MinotaurEntity))
                .applyTo(horizontal1);

        // Combo B: arco inverso izquierda → derecha (impacto ticks 5-8)
        HitWindow.of(5, 8)
                .shape(AttackShape.sector(3.2F, 90.0F))
                .anchor(1.4F, 0.0F, 1.4F)
                .sweepAngle(60.0F, -60.0F)
                .damage(9.0F)
                .knockback(0.6F)
                .filter(t -> !(t instanceof MinotaurEntity))
                .applyTo(horizontal2);

        // Hachazo vertical: desciende de arriba al suelo (impacto ticks 17-20). Rompe escudos.
        HitWindow.of(17, 20)
                .shape(AttackShape.sector(2.8F, 50.0F))
                .anchor(1.6F, 0.0F, 2.5F)
                .sweepHeight(2.5F, 0.0F)
                .damage(16.0F)
                .knockback(0.3F)
                .filter(t -> !(t instanceof MinotaurEntity))
                .onHit((attacker, target) -> {
                    if (target instanceof Player player && player.isBlocking()) {
                        player.disableShield(true);
                    }
                })
                .applyTo(vertical);

        // Empuje con el mango: poco daño, mucho knockback (impacto ticks 4-7)
        HitWindow.of(4, 7)
                .shape(AttackShape.sector(2.0F, 70.0F))
                .anchor(1.2F, 0.0F, 1.2F)
                .damage(4.0F)
                .knockback(1.4F)
                .filter(t -> !(t instanceof MinotaurEntity))
                .applyTo(push);

        // --- Play conditions: los loops de locomoción siguen el estado del FSM ---
        walk.setPlayCondition(anim ->
                serverState() == MinotaurState.IDLE
                        && this.getDeltaMovement().horizontalDistanceSqr() > 2.5E-7);
        run.setPlayCondition(anim ->
                serverState() == MinotaurState.CHASE
                        && this.getDeltaMovement().horizontalDistanceSqr() > 2.5E-7);
        combatIdle.setPlayCondition(anim -> serverState() == MinotaurState.COMBAT_IDLE);
        chargeLoop.setPlayCondition(anim -> serverState() == MinotaurState.CHARGE_RUN);

        this.animator
                .register(idle).register(walk).register(run).register(combatIdle).register(chargeLoop)
                .register(hurt).register(death)
                .register(spotted).register(horizontal1).register(horizontal2)
                .register(vertical).register(push)
                .register(chargeStart).register(chargeHit).register(chargeStun);
    }
}
