package net.darkblade.deluxelib.test.minotaur.behavior;

import net.darkblade.deluxelib.entity.ai.automaton.behavior.Behavior;
import net.darkblade.deluxelib.entity.ai.automaton.behavior.BehaviorContext;
import net.darkblade.deluxelib.test.minotaur.MinotaurCtx;
import net.darkblade.deluxelib.test.minotaur.MinotaurEntity;
import net.darkblade.deluxelib.test.minotaur.MinotaurState;
import org.jetbrains.annotations.Nullable;

/**
 * Grito de alerta: se ejecuta una sola vez al detectar al jugador.
 * Se yergue, ruge (target_spotted) y adopta la guardia de combate.
 */
public class SpottedBehavior implements Behavior<MinotaurEntity, MinotaurState> {

    @Override
    public void onEnter(MinotaurEntity entity, BehaviorContext context) {
        entity.getNavigation().stop();
        entity.getAnimator().play(entity.getAnimator().getByName("target_spotted"));
        // TODO: sonido de rugido aquí (entity.playSound(...))
    }

    @Override
    public @Nullable Integer tick(MinotaurEntity entity, BehaviorContext context) {
        if (entity.getTarget() != null) {
            entity.getLookControl().setLookAt(entity.getTarget());
        }

        if (context.ticksInState() >= MinotaurCtx.SPOTTED_ROAR_TICKS) {
            return MinotaurState.COMBAT_IDLE.id();
        }

        return null;
    }

    @Override
    public boolean canBeInterrupted(MinotaurEntity entity, BehaviorContext context, int interruptingStateId) {
        // El rugido de presentación no se corta ni por daño
        return false;
    }
}
