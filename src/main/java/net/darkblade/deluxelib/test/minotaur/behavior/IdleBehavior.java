package net.darkblade.deluxelib.test.minotaur.behavior;

import net.darkblade.deluxelib.entity.ai.automaton.behavior.Behavior;
import net.darkblade.deluxelib.entity.ai.automaton.behavior.BehaviorContext;
import net.darkblade.deluxelib.test.minotaur.MinotaurCtx;
import net.darkblade.deluxelib.test.minotaur.MinotaurEntity;
import net.darkblade.deluxelib.test.minotaur.MinotaurState;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Reposo y patrulla pasiva. El StateMachineGoal monopoliza los flags MOVE/LOOK,
 * así que el wander se implementa aquí en vez de con un RandomStrollGoal aparte.
 */
public class IdleBehavior implements Behavior<MinotaurEntity, MinotaurState> {

    @Override
    public @Nullable Integer tick(MinotaurEntity entity, BehaviorContext context) {
        // El targeting del automaton llena getTarget(); al detectar al jugador, ruge
        if (entity.getTarget() != null && entity.getTarget().isAlive()) {
            return MinotaurState.SPOTTED.id();
        }

        // Patrulla ocasional
        if (entity.getNavigation().isDone() && entity.getRandom().nextFloat() < 0.01F) {
            final Vec3 pos = DefaultRandomPos.getPos(entity, 10, 7);
            if (pos != null) {
                entity.getNavigation().moveTo(pos.x, pos.y, pos.z, MinotaurCtx.WALK_SPEED);
            }
        }

        return null;
    }

    @Override
    public void onExit(MinotaurEntity entity, BehaviorContext context, boolean interrupted) {
        entity.getNavigation().stop();
    }
}
