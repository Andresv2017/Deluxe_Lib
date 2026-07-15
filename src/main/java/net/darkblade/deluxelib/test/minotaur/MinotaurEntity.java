package net.darkblade.deluxelib.test.minotaur;

import net.darkblade.deluxelib.anim.AnimSource;
import net.darkblade.deluxelib.anim.Animatable;
import net.darkblade.deluxelib.anim.Loop;
import net.darkblade.deluxelib.anim.MobAnimator;
import net.darkblade.deluxelib.anim.StandardAnimation;
import net.darkblade.deluxelib.combat.AttackShape;
import net.darkblade.deluxelib.combat.HitWindow;
import net.darkblade.deluxelib.entity.CortexMonster;
import net.darkblade.deluxelib.entity.ai.cortex.Cortex;
import net.darkblade.deluxelib.entity.ai.cortex.behavior.BehaviorContext;
import net.darkblade.deluxelib.entity.ai.cortex.behavior.impl.AnimatedMeleeBehavior;
import net.darkblade.deluxelib.entity.ai.cortex.behavior.impl.ChaseTargetBehavior;
import net.darkblade.deluxelib.entity.ai.cortex.behavior.impl.GuardBehavior;
import net.darkblade.deluxelib.entity.ai.cortex.behavior.impl.TimedAnimationBehavior;
import net.darkblade.deluxelib.entity.ai.cortex.behavior.impl.WanderBehavior;
import net.darkblade.deluxelib.entity.ai.cortex.target.impl.CompositeTargeting;
import net.darkblade.deluxelib.entity.ai.cortex.target.impl.HurtByAttackerTargeting;
import net.darkblade.deluxelib.entity.ai.cortex.target.impl.NearestEntityTargeting;
import net.darkblade.deluxelib.entity.ai.pathing.DirectionalMoveControl;
import net.darkblade.deluxelib.entity.ai.rotation.SmoothBodyRotationControl;
import net.darkblade.deluxelib.test.minotaur.behavior.ChargeHitBehavior;
import net.darkblade.deluxelib.test.minotaur.behavior.ChargeRunBehavior;
import net.darkblade.deluxelib.test.minotaur.behavior.ChargeStunBehavior;
import net.darkblade.deluxelib.test.minotaur.behavior.ChargeWindupBehavior;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Mini-boss minotauro: esqueleto de cableado del sistema Cortex + MobAnimator.
 *
 * <p>El boilerplate (sync de estado, reenvío de eventos al FSM, goal del cortex)
 * vive en {@link CortexMonster}. Aquí solo queda lo propio del minotauro: su
 * repertorio de ataques ({@link #pickAttack}), la embestida y las animaciones.</p>
 *
 * <p>Las animaciones están registradas con sus duraciones y HitWindows pero SIN
 * definiciones de keyframes todavía (ver TODO en {@link #registerAnimations()}). No
 * registrar en TestRegistry ni conectar renderer hasta tener las de Blockbench.</p>
 */
public class MinotaurEntity extends CortexMonster<MinotaurEntity, MinotaurState> implements Animatable<MinotaurEntity> {

    private final MobAnimator<MinotaurEntity> animator;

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
    protected MinotaurState defaultState() {
        return MinotaurState.IDLE;
    }

    @Override
    protected Cortex<MinotaurEntity, MinotaurState> buildCortex() {
        return Cortex.<MinotaurEntity, MinotaurState>builder(MinotaurState.IDLE)
                .register(MinotaurState.IDLE,
                        new WanderBehavior<MinotaurEntity, MinotaurState>(MinotaurCtx.WALK_SPEED)
                                .onTargetFound(MinotaurState.SPOTTED))
                .register(MinotaurState.SPOTTED,
                        new TimedAnimationBehavior<MinotaurEntity, MinotaurState>(
                                "target_spotted", MinotaurCtx.SPOTTED_ROAR_TICKS, MinotaurState.COMBAT_IDLE)
                                .faceTarget())
                .register(MinotaurState.CHASE,
                        new ChaseTargetBehavior<MinotaurEntity, MinotaurState>(MinotaurCtx.RUN_SPEED, MinotaurEntity::pickAttack)
                                .guard(MinotaurState.COMBAT_IDLE, MinotaurCtx.MELEE_RANGE))
                .register(MinotaurState.COMBAT_IDLE,
                        new GuardBehavior<MinotaurEntity, MinotaurState>(MinotaurEntity::pickAttack)
                                .chase(MinotaurState.CHASE, MinotaurCtx.MELEE_RANGE + 1.0F))
                // Combo horizontal: A encadena a B (75%) si el objetivo sigue en rango
                .register(MinotaurState.ATTACK_HORIZONTAL_1,
                        new AnimatedMeleeBehavior<MinotaurEntity, MinotaurState>("attack_horizontal_1", 15, MinotaurState.COMBAT_IDLE)
                                .faceTargetUntil(6)
                                .combo(MinotaurState.ATTACK_HORIZONTAL_2, 0.75F, MinotaurCtx.MELEE_RANGE + 0.5F)
                                .cooldown(MinotaurCtx.NEXT_MELEE_TIME, MinotaurCtx.MELEE_COOLDOWN))
                .register(MinotaurState.ATTACK_HORIZONTAL_2,
                        new AnimatedMeleeBehavior<MinotaurEntity, MinotaurState>("attack_horizontal_2", 15, MinotaurState.COMBAT_IDLE)
                                .faceTargetUntil(4)
                                .cooldown(MinotaurCtx.NEXT_MELEE_TIME, MinotaurCtx.MELEE_COOLDOWN))
                .register(MinotaurState.ATTACK_VERTICAL,
                        new AnimatedMeleeBehavior<MinotaurEntity, MinotaurState>("attack_vertical", 35, MinotaurState.COMBAT_IDLE)
                                .faceTargetUntil(16)
                                .cooldown(MinotaurCtx.NEXT_MELEE_TIME, MinotaurCtx.MELEE_COOLDOWN))
                .register(MinotaurState.ATTACK_PUSH,
                        new AnimatedMeleeBehavior<MinotaurEntity, MinotaurState>("attack_push", 12, MinotaurState.COMBAT_IDLE)
                                .faceTargetUntil(3)
                                .cooldown(MinotaurCtx.NEXT_MELEE_TIME, MinotaurCtx.MELEE_COOLDOWN))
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
     * Selección de ataque compartida por CHASE y COMBAT_IDLE (vía AttackSelector).
     * Devuelve null si nada es viable (cooldowns / rango) y hay que seguir
     * persiguiendo o guardando.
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
    // Reacciones (el reenvío de eventos al FSM lo hace CortexMonster)
    // ------------------------------------------------------------------

    @Override
    public boolean hurt(@NotNull DamageSource source, float amount) {
        final boolean wasHurt = super.hurt(source, amount);

        // Flinch de hurt solo fuera de los swings (super armor durante ataques/embestida)
        if (wasHurt && !level().isClientSide) {
            final MinotaurState state = serverState();
            if (state == MinotaurState.IDLE || state == MinotaurState.CHASE
                    || state == MinotaurState.COMBAT_IDLE || state == MinotaurState.CHARGE_STUN) {
                this.animator.play(this.animator.getByName("hurt"));
            }
        }

        return wasHurt;
    }

    // ------------------------------------------------------------------
    // Animaciones (muerte: registerDeath dispara la animación al morir y
    // retrasa la eliminación hasta que termina — ver MobAnimator)
    // ------------------------------------------------------------------

    @Override
    public @NotNull MobAnimator<MinotaurEntity> animator() {
        return this.animator;
    }

    @Override
    public void registerAnimations() {
        // TODO(Blockbench): aún no existen los keyframes. Reemplazar cada `() -> null`
        //  por su definición real (p.ej. () -> MinotaurAnimation.IDLE) cuando estén.
        //  Con suppliers null el servidor funciona completo (FSM, HitWindows, sync),
        //  pero el cliente no puede renderizarlas: no conectar el modelo/renderer aún.

        // --- Bloque 1: locomoción (loops, arrancan solos por play condition) ---
        StandardAnimation idle       = new StandardAnimation("idle",        new AnimSource(() -> null), Loop.REPEATING, 0, 3, 2.5F);
        StandardAnimation walk       = new StandardAnimation("walk",        new AnimSource(() -> null), Loop.REPEATING, 0, 2, 1.2F);
        StandardAnimation run        = new StandardAnimation("run",         new AnimSource(() -> null), Loop.REPEATING, 0, 1, 0.6F);
        StandardAnimation combatIdle = new StandardAnimation("combat_idle", new AnimSource(() -> null), Loop.REPEATING, 0, 1, 1.5F);
        StandardAnimation chargeLoop = new StandardAnimation("charge_loop", new AnimSource(() -> null), Loop.REPEATING, 0, 1, 0.5F);

        // --- Bloque 2: reacciones ---
        StandardAnimation hurt  = new StandardAnimation("hurt",  new AnimSource(() -> null), Loop.PLAY_ONCE, 0, 0, 0.3F);
        StandardAnimation death = new StandardAnimation("death", new AnimSource(() -> null), Loop.PLAY_ONCE, 0, 0, 2.0F);

        // --- Bloques 3 y 4: one-shots disparados por los behaviors en onEnter ---
        StandardAnimation spotted     = new StandardAnimation("target_spotted",      new AnimSource(() -> null), Loop.PLAY_ONCE, 0, 0, 1.0F);
        StandardAnimation horizontal1 = new StandardAnimation("attack_horizontal_1", new AnimSource(() -> null), Loop.PLAY_ONCE, 0, 0, 0.75F);
        StandardAnimation horizontal2 = new StandardAnimation("attack_horizontal_2", new AnimSource(() -> null), Loop.PLAY_ONCE, 0, 0, 0.75F);
        StandardAnimation vertical    = new StandardAnimation("attack_vertical",     new AnimSource(() -> null), Loop.PLAY_ONCE, 0, 0, 1.75F);
        StandardAnimation push        = new StandardAnimation("attack_push",         new AnimSource(() -> null), Loop.PLAY_ONCE, 0, 0, 0.6F);
        StandardAnimation chargeStart = new StandardAnimation("charge_start",        new AnimSource(() -> null), Loop.PLAY_ONCE, 0, 0, 0.75F);
        StandardAnimation chargeHit   = new StandardAnimation("charge_hit",          new AnimSource(() -> null), Loop.PLAY_ONCE, 0, 0, 0.5F);
        StandardAnimation chargeStun  = new StandardAnimation("charge_stun",         new AnimSource(() -> null), Loop.PLAY_ONCE, 0, 0, 2.0F);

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
                        && this.isMoving());
        run.setPlayCondition(anim ->
                serverState() == MinotaurState.CHASE
                        && this.isMoving());
        combatIdle.setPlayCondition(anim -> serverState() == MinotaurState.COMBAT_IDLE);
        chargeLoop.setPlayCondition(anim -> serverState() == MinotaurState.CHARGE_RUN);

        this.animator
                .register(idle).register(walk).register(run).register(combatIdle).register(chargeLoop)
                .register(hurt).registerDeath(death)
                .register(spotted).register(horizontal1).register(horizontal2)
                .register(vertical).register(push)
                .register(chargeStart).register(chargeHit).register(chargeStun);
    }
}
