package net.darkblade.deluxelib.test.minotaur.behavior;

import net.darkblade.deluxelib.entity.ai.automaton.behavior.Behavior;
import net.darkblade.deluxelib.entity.ai.automaton.behavior.BehaviorContext;
import net.darkblade.deluxelib.test.minotaur.MinotaurCtx;
import net.darkblade.deluxelib.test.minotaur.MinotaurEntity;
import net.darkblade.deluxelib.test.minotaur.MinotaurState;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.Nullable;

/**
 * Persecución activa (animación run). Corre hacia el objetivo y, en cuanto un
 * ataque es viable (rango + cooldown), transiciona hacia él.
 */
public class ChaseBehavior implements Behavior<MinotaurEntity, MinotaurState> {

    @Override
    public @Nullable Integer tick(MinotaurEntity entity, BehaviorContext context) {
        final LivingEntity target = entity.getTarget();
        if (target == null) {
            return null; // la GlobalRule de "target perdido" se encarga de volver a IDLE
        }

        entity.getLookControl().setLookAt(target);

        // Repath barato: cada 10 ticks, no cada tick
        if (context.ticksInState() % 10 == 0) {
            entity.getNavigation().moveTo(target, MinotaurCtx.RUN_SPEED);
        }

        final MinotaurState attack = entity.pickAttack(context);
        if (attack != null) {
            return attack.id();
        }

        // Llegó a rango pero los ataques están en cooldown: guardia táctica
        if (entity.distanceTo(target) <= MinotaurCtx.MELEE_RANGE) {
            return MinotaurState.COMBAT_IDLE.id();
        }

        return null;
    }

    @Override
    public void onExit(MinotaurEntity entity, BehaviorContext context, boolean interrupted) {
        entity.getNavigation().stop();
    }
}
