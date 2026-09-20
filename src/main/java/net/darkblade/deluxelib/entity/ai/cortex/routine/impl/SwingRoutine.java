package net.darkblade.deluxelib.entity.ai.cortex.routine.impl;

import net.darkblade.deluxelib.anim.Animatable;
import net.darkblade.deluxelib.entity.ai.cortex.Blackboard;
import net.darkblade.deluxelib.entity.ai.cortex.BlackboardKey;
import net.darkblade.deluxelib.entity.ai.cortex.CortexState;
import net.darkblade.deluxelib.entity.ai.cortex.routine.Routine;
import net.darkblade.deluxelib.entity.ai.cortex.routine.StrikePicker;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Estado genérico de ataque cuerpo a cuerpo animado.
 *
 * <p>El daño NO vive aquí: lo aplica la {@link net.darkblade.deluxelib.combat.HitWindow} atada a la
 * animación. Esta rutina solo gobierna el tiempo del estado, el encaramiento durante la fase de
 * anticipación, el encadenado opcional de combos y el cooldown compartido de ataque.</p>
 *
 * <p>Por defecto un golpe empezado está comprometido (super armor): no se puede interrumpir.
 * Desactívalo con {@link #interruptible()}.</p>
 *
 * <pre>{@code
 * new SwingRoutine<>("attack_slash", 15, MyState.COMBAT_IDLE)
 *         .faceTargetUntil(6)
 *         .combo(MyState.ATTACK_SLASH_2, 0.75F, MELEE_RANGE + 0.5F)
 *         .cooldown(NEXT_MELEE_TIME, MELEE_COOLDOWN)
 * }</pre>
 *
 * @param <E> tipo de la entidad
 * @param <S> enum de estados
 */
public class SwingRoutine<E extends Mob & Animatable<E>, S extends Enum<S> & CortexState> implements Routine<E, S> {

    private final String animationName;
    private final int durationTicks;
    private final S recoveryState;

    /** Hasta este tick la entidad sigue girando hacia el objetivo (anticipación);
     * a partir de ahí, el golpe queda comprometido en esa dirección. */
    private int faceTargetUntilTick;

    /** Continuaciones con peso, en orden de declaración — ver {@link #combo}. */
    private final List<ComboBranch<S>> comboBranches = new ArrayList<>(2);

    /** Una declaración de {@link #combo}: encadena a {@code state} si el objetivo sigue dentro de
     * {@code range} y la tirada pasa. */
    private record ComboBranch<S>(S state, float chance, float range) {
    }

    @Nullable
    private BlackboardKey<Long> cooldownKey;
    private int cooldownTicks;

    private boolean interruptible;

    /**
     * @param animationName animación de ataque one-shot reproducida al entrar
     * @param durationTicks duración total del estado de ataque
     * @param recoveryState estado al que volver cuando el golpe termina (normalmente una guardia)
     */
    public SwingRoutine(String animationName, int durationTicks, S recoveryState) {
        this.animationName = animationName;
        this.durationTicks = durationTicks;
        this.recoveryState = recoveryState;
    }

    /**
     * Sigue al objetivo durante la fase de anticipación, hasta este tick incluido.
     */
    public SwingRoutine<E, S> faceTargetUntil(int tick) {
        this.faceTargetUntilTick = tick;
        return this;
    }

    /**
     * Encadena a un estado de ataque de continuación cuando el golpe termina, saltándose el estado
     * de recuperación, si el objetivo sigue dentro de {@code range} y la tirada pasa.
     *
     * <p>Llámalo más de una vez para varias continuaciones. Se prueban en orden de declaración y
     * gana la primera que pasa ambas comprobaciones, así que declara las de corto alcance antes que
     * las de largo. Las probabilidades son condicionales, no una partición.</p>
     */
    public SwingRoutine<E, S> combo(S followup, float chance, float range) {
        this.comboBranches.add(new ComboBranch<>(followup, chance, range));
        return this;
    }

    /**
     * Guarda {@code gameTime + ticks} bajo {@code key} al salir (haya encadenado el ataque o no),
     * para que el {@link StrikePicker} pueda condicionar el siguiente ataque.
     */
    public SwingRoutine<E, S> cooldown(BlackboardKey<Long> key, int ticks) {
        this.cooldownKey = key;
        this.cooldownTicks = ticks;
        return this;
    }

    /**
     * Permite interrumpir el golpe (por defecto: comprometido / super armor).
     */
    public SwingRoutine<E, S> interruptible() {
        this.interruptible = true;
        return this;
    }

    @Override
    public void enter(E entity, Blackboard bb) {
        entity.getNavigation().stop();
        entity.animator().play(entity.animator().getByName(animationName));
    }

    @Override
    public @Nullable S run(E entity, Blackboard bb) {
        final LivingEntity target = entity.getTarget();

        if (target != null && bb.stateAge() <= faceTargetUntilTick) {
            entity.getLookControl().setLookAt(target);
        }

        if (bb.stateAge() < durationTicks) {
            return null;
        }

        // Encadenado de combo: va directo al siguiente golpe sin volver a la guardia
        if (target != null) {
            final float distance = entity.distanceTo(target);
            for (ComboBranch<S> branch : comboBranches) {
                if (distance <= branch.range() && entity.getRandom().nextFloat() < branch.chance()) {
                    return branch.state();
                }
            }
        }

        return recoveryState;
    }

    @Override
    public boolean allowsInterrupt(E entity, Blackboard bb, S incoming) {
        return interruptible;
    }

    @Override
    public void exit(E entity, Blackboard bb, boolean interrupted) {
        if (interrupted) {
            entity.animator().stop(entity.animator().getByName(animationName));
        }

        if (cooldownKey != null) {
            bb.put(cooldownKey, entity.level().getGameTime() + cooldownTicks);
        }
    }

}
