package net.darkblade.deluxelib.test.minotaur.behavior;

import net.darkblade.deluxelib.entity.ai.automaton.behavior.Behavior;
import net.darkblade.deluxelib.entity.ai.automaton.behavior.BehaviorContext;
import net.darkblade.deluxelib.test.minotaur.MinotaurCtx;
import net.darkblade.deluxelib.test.minotaur.MinotaurEntity;
import net.darkblade.deluxelib.test.minotaur.MinotaurState;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.Nullable;

/**
 * Guardia de combate: pausa táctica mientras los ataques están en cooldown.
 * Postura agresiva encarando al objetivo (la animación combat_idle hace el balanceo).
 */
public class CombatIdleBehavior implements Behavior<MinotaurEntity, MinotaurState> {

    @Override
    public void onEnter(MinotaurEntity entity, BehaviorContext context) {
        entity.getNavigation().stop();
    }

    @Override
    public @Nullable Integer tick(MinotaurEntity entity, BehaviorContext context) {
        final LivingEntity target = entity.getTarget();
        if (target == null) {
            return null; // GlobalRule → IDLE
        }

        entity.getLookControl().setLookAt(target);

        final MinotaurState attack = entity.pickAttack(context);
        if (attack != null) {
            return attack.id();
        }

        // El objetivo se aleja: retomar la persecución
        if (entity.distanceTo(target) > MinotaurCtx.MELEE_RANGE + 1.0F) {
            return MinotaurState.CHASE.id();
        }

        // TODO: strafe lateral lento alrededor del objetivo para venderlo mejor

        return null;
    }
}
