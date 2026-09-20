package net.darkblade.deluxelib.entity.ai.cortex;

import net.darkblade.deluxelib.entity.ai.cortex.routine.Routine;
import net.darkblade.deluxelib.entity.ai.cortex.sense.Sense;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;

/**
 * Máquina de estados finita para IA de entidades: el "cerebro de combate".
 *
 * <p>Asocia cada constante de un enum de estados a una {@link Routine}. Cada tick corre la rutina
 * activa, que puede pedir un cambio devolviendo otro estado. Los cambios también pueden llegar de
 * fuera del tick — daño, reflejos, {@link #queueSwitch} — y esos pasan por una cola FIFO que se
 * drena al final del tick: gana la primera petición que la rutina activa acepta.</p>
 *
 * <h4>Orden de un tick</h4>
 * <ol>
 *   <li>{@link Sense#update} — percepción</li>
 *   <li>{@link Reflex#check} — reglas transversales</li>
 *   <li>{@link Routine#run}</li>
 *   <li>drenaje de la cola de transiciones</li>
 * </ol>
 *
 * <p>Por defecto toda transición está permitida; {@link CortexBuilder#deny} pone en lista negra las
 * que nunca deben ocurrir.</p>
 *
 * <p>Se construye con {@link #builder(Enum)}.</p>
 *
 * @param <E> tipo de la entidad
 * @param <S> enum de estados
 */
public class Cortex<E, S extends Enum<S> & CortexState> {

    private final EnumMap<S, Routine<E, S>> routines;
    private final EnumMap<S, EnumSet<S>> denied;
    private final List<Reflex<E, S>> reflexes;
    private final S[] states;

    @Nullable
    private final Sense<? super E> sense;

    private final Blackboard blackboard = new Blackboard();
    private final Deque<S> pending = new ArrayDeque<>();

    private S activeState;
    private Routine<E, S> activeRoutine;
    private int stateAge;
    private float lastDamage;

    Cortex(CortexBuilder<E, S> builder) {
        this.routines = builder.routines;
        this.denied = builder.denied;
        this.reflexes = builder.reflexes;
        this.sense = builder.sense;
        this.activeState = builder.initialState;
        this.states = builder.initialState.getDeclaringClass().getEnumConstants();
        this.stateAge = 0;
    }

    public static <E, S extends Enum<S> & CortexState> CortexBuilder<E, S> builder(S initialState) {
        return new CortexBuilder<>(initialState);
    }

    /** Arranca el cortex en su estado inicial. */
    public void engage(E entity) {
        this.activeRoutine = this.routines.get(this.activeState);
        if (this.activeRoutine == null) {
            throw new IllegalStateException(String.format(
                    "[DeluxeLib] El estado inicial '%s' no tiene rutina asociada. Registrados: %s",
                    this.activeState.name(), this.routines.keySet()));
        }

        this.stateAge = 0;
        this.blackboard.setStateAge(0);
        this.blackboard.setInterrupted(false);

        if (this.sense != null) {
            this.sense.attach(entity);
        }

        this.activeRoutine.enter(entity, this.blackboard);
    }

    /** Para el cortex y saca a la rutina activa. */
    public void disengage(E entity) {
        if (this.activeRoutine != null) {
            this.activeRoutine.exit(entity, this.blackboard, false);
        }

        if (this.sense != null) {
            this.sense.detach(entity);
        }
    }

    /**
     * Avanza un tick. Junto con {@link #engage} y {@link #disengage} hay que llamarlo para que
     * esto funcione; {@link net.darkblade.deluxelib.entity.ai.cortex.goal.CortexGoal} lo hace solo.
     */
    public void tick(E entity) {
        if (this.activeRoutine == null) {
            return;
        }

        if (this.sense != null) {
            this.sense.update(entity);
        }

        this.stateAge++;
        this.blackboard.setStateAge(this.stateAge);

        runReflexes(entity);

        final S next = this.activeRoutine.run(entity, this.blackboard);

        if (next != null && next != this.activeState) {
            switchTo(entity, next, false);
        }

        applyPending(entity);
    }

    /** Avisa de que la entidad recibió daño. */
    public void signalDamage(E entity, @Nullable DamageSource source, float amount) {
        if (this.activeRoutine == null) {
            return;
        }

        this.lastDamage = amount;

        if (this.sense != null) {
            this.sense.onDamaged(entity, source, amount);
        }

        final S next = this.activeRoutine.onDamaged(entity, this.blackboard, amount);
        if (next != null && next != this.activeState) {
            this.pending.add(next);
        }
    }

    /** Avisa de que la entidad murió. */
    public void signalDeath(E entity) {
        if (this.activeRoutine != null) {
            this.activeRoutine.onDeath(entity, this.blackboard);
        }
    }

    /** Avisa de que el objetivo cambió. */
    public void signalTargetChange(E entity, @Nullable LivingEntity previous, @Nullable LivingEntity current) {
        if (this.activeRoutine != null) {
            this.activeRoutine.onTargetSwap(entity, this.blackboard, previous, current);
        }
    }

    /** Avisa de que se aplicó un efecto a la entidad. */
    public void signalEffect(E entity, @Nullable MobEffectInstance effect) {
        if (this.activeRoutine != null) {
            this.activeRoutine.onEffect(entity, this.blackboard, effect);
        }
    }

    /** Encola una transición interrumpida, al final de la cola del tick. */
    public void queueSwitch(S target) {
        this.pending.add(target);
    }

    /** Reflejos, en orden de registro. El primero que devuelve algo gana y corta. */
    private void runReflexes(E entity) {
        for (final Reflex<E, S> reflex : this.reflexes) {
            final S target = reflex.check(entity, this.blackboard, this.activeState);
            if (target != null && target != this.activeState) {
                this.pending.add(target);
                break;
            }
        }
    }

    /** Drena la cola en orden de llegada. La primera que se aplica gana; el resto se tira. */
    private void applyPending(E entity) {
        S target;
        while ((target = this.pending.poll()) != null) {
            if (tryApply(entity, target)) {
                break;
            }
        }

        this.pending.clear();
    }

    /** Aplica una petición encolada respetando el super armor de la rutina activa. */
    private boolean tryApply(E entity, S target) {
        if (!this.activeRoutine.allowsInterrupt(entity, this.blackboard, target)) {
            return false;
        }

        switchTo(entity, target, true);

        return true;
    }

    /** Cambio de estado con sus hooks de ciclo de vida. */
    private void switchTo(E entity, S target, boolean interrupt) {
        final Routine<E, S> targetRoutine = this.routines.get(target);
        if (targetRoutine == null) {
            return;
        }

        if (isDenied(this.activeState, target)) {
            return;
        }

        this.blackboard.setInterrupted(interrupt);
        this.activeRoutine.exit(entity, this.blackboard, interrupt);

        final S previous = this.activeState;

        this.activeState = target;
        this.activeRoutine = targetRoutine;

        this.stateAge = 0;

        this.blackboard.setStateAge(0);
        this.blackboard.setPriorState(previous.id());
        // El estado nuevo arranca sin interrumpir: la bandera describía la salida anterior.
        this.blackboard.setInterrupted(false);

        this.activeRoutine.enter(entity, this.blackboard);
    }

    private boolean isDenied(S from, S to) {
        final EnumSet<S> blocked = this.denied.get(from);
        return blocked != null && blocked.contains(to);
    }

    /** Resuelve un id de red al estado correspondiente. Solo para deserializar. */
    @Nullable
    public S stateOf(int stateId) {
        for (final S state : this.states) {
            if (state.id() == stateId) {
                return state;
            }
        }

        return null;
    }

    public S activeState() {
        return this.activeState;
    }

    public int activeStateId() {
        return this.activeState.id();
    }

    public int stateAge() {
        return this.stateAge;
    }

    public Blackboard blackboard() {
        return this.blackboard;
    }

    public boolean isActive(S state) {
        return this.activeState == state;
    }

    public float lastDamage() {
        return this.lastDamage;
    }

}
