package net.darkblade.deluxelib.entity.ai.cortex.routine.impl;

import net.darkblade.deluxelib.anim.Animatable;
import net.darkblade.deluxelib.entity.ai.cortex.Blackboard;
import net.darkblade.deluxelib.entity.ai.cortex.CortexState;
import net.darkblade.deluxelib.entity.ai.cortex.routine.Routine;
import net.minecraft.world.entity.Mob;
import org.jetbrains.annotations.Nullable;

/**
 * Reproduce una animación one-shot, espera un número fijo de ticks y transiciona.
 *
 * <p>Cubre el patrón habitual de "estado cinemático": rugidos de alerta, aturdimientos, burlas,
 * celebraciones, intros de spawn. Por defecto el estado es ininterrumpible y no sigue al objetivo;
 * actívalo con {@link #faceTarget()} / {@link #interruptible()}.</p>
 *
 * <p>Extiéndela y sobreescribe {@link #enter} (llamando a {@code super}) para añadir efectos
 * puntuales como empujones o partículas.</p>
 *
 * @param <E> tipo de la entidad
 * @param <S> enum de estados
 */
public class ScriptedRoutine<E extends Mob & Animatable<E>, S extends Enum<S> & CortexState> implements Routine<E, S> {

    @Nullable
    private final String animationName;
    private final int durationTicks;
    private final S nextState;

    private boolean faceTarget;
    private boolean interruptible;

    /**
     * @param animationName animación one-shot reproducida al entrar, o {@code null} para una
     *                      espera pura
     * @param durationTicks cuánto dura el estado
     * @param nextState     estado al que ir cuando se acaba el tiempo
     */
    public ScriptedRoutine(@Nullable String animationName, int durationTicks, S nextState) {
        this.animationName = animationName;
        this.durationTicks = durationTicks;
        this.nextState = nextState;
    }

    /**
     * Mantiene a la entidad mirando a su objetivo durante toda la duración.
     */
    public ScriptedRoutine<E, S> faceTarget() {
        this.faceTarget = true;
        return this;
    }

    /**
     * Permite que otros estados interrumpan a este (por defecto: ininterrumpible).
     */
    public ScriptedRoutine<E, S> interruptible() {
        this.interruptible = true;
        return this;
    }

    @Override
    public void enter(E entity, Blackboard bb) {
        entity.getNavigation().stop();
        if (animationName != null) {
            entity.animator().play(entity.animator().getByName(animationName));
        }
    }

    @Override
    public @Nullable S run(E entity, Blackboard bb) {
        if (faceTarget && entity.getTarget() != null) {
            entity.getLookControl().setLookAt(entity.getTarget());
        }

        if (bb.stateAge() >= durationTicks) {
            return nextState;
        }

        return null;
    }

    @Override
    public boolean allowsInterrupt(E entity, Blackboard bb, S incoming) {
        return interruptible;
    }

    @Override
    public void exit(E entity, Blackboard bb, boolean interrupted) {
        if (interrupted && animationName != null) {
            entity.animator().stop(entity.animator().getByName(animationName));
        }
    }

}
