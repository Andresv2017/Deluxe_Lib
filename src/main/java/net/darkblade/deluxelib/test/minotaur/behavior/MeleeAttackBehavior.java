package net.darkblade.deluxelib.test.minotaur.behavior;

import net.darkblade.deluxelib.entity.ai.automaton.behavior.Behavior;
import net.darkblade.deluxelib.entity.ai.automaton.behavior.BehaviorContext;
import net.darkblade.deluxelib.test.minotaur.MinotaurCtx;
import net.darkblade.deluxelib.test.minotaur.MinotaurEntity;
import net.darkblade.deluxelib.test.minotaur.MinotaurState;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.Nullable;

/**
 * Behavior genérico para los 4 ataques melee (horizontal 1/2, vertical, push).
 * El daño NO vive aquí: lo aplica el {@link net.darkblade.deluxelib.combat.HitWindow}
 * atado a la animación en initAnimations(). Este behavior solo gobierna el timing
 * del estado, el encaramiento durante la anticipación y el encadenado del combo.
 */
public class MeleeAttackBehavior implements Behavior<MinotaurEntity, MinotaurState> {

    private final String animationName;
    private final int durationTicks;
    /** Hasta este tick el minotauro sigue girando hacia el objetivo (anticipación);
     * después el swing queda comprometido en esa dirección. */
    private final int faceTargetUntilTick;
    /** Estado al que encadena al terminar (combo A → combo B), o null para volver a guardia. */
    @Nullable
    private final MinotaurState comboFollowup;
    private final float comboChance;

    public MeleeAttackBehavior(String animationName, int durationTicks, int faceTargetUntilTick) {
        this(animationName, durationTicks, faceTargetUntilTick, null, 0.0F);
    }

    public MeleeAttackBehavior(String animationName, int durationTicks, int faceTargetUntilTick,
                               @Nullable MinotaurState comboFollowup, float comboChance) {
        this.animationName = animationName;
        this.durationTicks = durationTicks;
        this.faceTargetUntilTick = faceTargetUntilTick;
        this.comboFollowup = comboFollowup;
        this.comboChance = comboChance;
    }

    @Override
    public void onEnter(MinotaurEntity entity, BehaviorContext context) {
        entity.getNavigation().stop();
        entity.getAnimator().play(entity.getAnimator().getByName(animationName));
    }

    @Override
    public @Nullable Integer tick(MinotaurEntity entity, BehaviorContext context) {
        final LivingEntity target = entity.getTarget();

        // Sigue al objetivo solo durante la anticipación; el impacto va comprometido
        if (target != null && context.ticksInState() <= faceTargetUntilTick) {
            entity.getLookControl().setLookAt(target);
        }

        if (context.ticksInState() < durationTicks) {
            return null;
        }

        // Encadenado del combo: pasa directo al siguiente golpe sin volver a la postura base
        if (comboFollowup != null && target != null
                && entity.distanceTo(target) <= MinotaurCtx.MELEE_RANGE + 0.5F
                && entity.getRandom().nextFloat() < comboChance) {
            return comboFollowup.id();
        }

        return MinotaurState.COMBAT_IDLE.id();
    }

    @Override
    public boolean canBeInterrupted(MinotaurEntity entity, BehaviorContext context, int interruptingStateId) {
        // Super armor: un swing iniciado se termina (el hurt visual se gatea en MinotaurEntity.hurt)
        return false;
    }

    @Override
    public void onExit(MinotaurEntity entity, BehaviorContext context, boolean interrupted) {
        if (interrupted) {
            entity.getAnimator().stop(entity.getAnimator().getByName(animationName));
        }

        // El cooldown corre desde que el golpe termina, encadene o no
        context.set(MinotaurCtx.NEXT_MELEE_TIME, entity.level().getGameTime() + MinotaurCtx.MELEE_COOLDOWN);
    }
}
