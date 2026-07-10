package net.darkblade.deluxelib.test.minotaur.behavior;

import net.darkblade.deluxelib.entity.ai.cortex.behavior.BehaviorContext;
import net.darkblade.deluxelib.entity.ai.cortex.behavior.impl.TimedAnimationBehavior;
import net.darkblade.deluxelib.test.minotaur.MinotaurCtx;
import net.darkblade.deluxelib.test.minotaur.MinotaurEntity;
import net.darkblade.deluxelib.test.minotaur.MinotaurState;
import net.minecraft.world.phys.Vec3;

/**
 * Embestida D) Choque contra pared: rebota hacia atrás y queda mareado.
 * Es la ventana de castigo del jefe — 40 ticks vulnerable sin hacer nada
 * (no interrumpible: el mareo entero es la recompensa por hacerlo fallar).
 */
public class ChargeStunBehavior extends TimedAnimationBehavior<MinotaurEntity, MinotaurState> {

    public ChargeStunBehavior() {
        super("charge_stun", MinotaurCtx.CHARGE_STUN_TICKS, MinotaurState.COMBAT_IDLE);
    }

    @Override
    public void onEnter(MinotaurEntity entity, BehaviorContext context) {
        super.onEnter(entity, context);

        // Rebote físico contra la pared
        final Vec3 direction = context.get(MinotaurCtx.CHARGE_DIRECTION);
        entity.setDeltaMovement(direction.scale(-0.5).add(0.0, 0.3, 0.0));
    }

}
