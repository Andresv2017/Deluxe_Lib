package net.darkblade.deluxelib.test.minotaur.behavior;

import net.darkblade.deluxelib.entity.ai.automaton.behavior.Behavior;
import net.darkblade.deluxelib.entity.ai.automaton.behavior.BehaviorContext;
import net.darkblade.deluxelib.test.minotaur.MinotaurCtx;
import net.darkblade.deluxelib.test.minotaur.MinotaurEntity;
import net.darkblade.deluxelib.test.minotaur.MinotaurState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Embestida D) Choque contra pared: rebota hacia atrás y queda mareado.
 * Es la ventana de castigo del jefe — 40 ticks vulnerable sin hacer nada.
 */
public class ChargeStunBehavior implements Behavior<MinotaurEntity, MinotaurState> {

    @Override
    public void onEnter(MinotaurEntity entity, BehaviorContext context) {
        entity.getNavigation().stop();
        entity.getAnimator().play(entity.getAnimator().getByName("charge_stun"));

        // Rebote físico contra la pared
        final Vec3 direction = context.get(MinotaurCtx.CHARGE_DIRECTION);
        entity.setDeltaMovement(direction.scale(-0.5).add(0.0, 0.3, 0.0));
    }

    @Override
    public @Nullable Integer tick(MinotaurEntity entity, BehaviorContext context) {
        if (context.ticksInState() >= MinotaurCtx.CHARGE_STUN_TICKS) {
            return MinotaurState.COMBAT_IDLE.id();
        }

        return null;
    }

    @Override
    public boolean canBeInterrupted(MinotaurEntity entity, BehaviorContext context, int interruptingStateId) {
        // El mareo se cumple entero: es la recompensa del jugador por hacerlo fallar
        return false;
    }
}
