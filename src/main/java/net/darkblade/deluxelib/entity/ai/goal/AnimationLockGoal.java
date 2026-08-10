package net.darkblade.deluxelib.entity.ai.goal;

import net.darkblade.deluxelib.anim.Animatable;
import net.darkblade.deluxelib.anim.BaseAnimation;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;

import java.util.EnumSet;

/**
 * Freezes a mob for as long as an animation marked {@link BaseAnimation#locksMovement()} is the
 * active one on its layer. Register at the top priority (0) so it preempts locomotion and activity
 * goals through their shared MOVE/LOOK flags.
 *
 * <p>This is what lets an activity chain's exit clip play out with the mob planted. A
 * {@link PhasedActivityGoal} fires its exit as its last act and then ends, releasing its own flags;
 * without this goal a stroll or follow goal would claim MOVE on the very next tick and the mob would
 * slide across the ground wearing the settle pose. The handover is gapless: within one
 * {@code GoalSelector.tick()} the finished activity goal is stopped in the cleanup pass and this goal
 * starts in the update pass, and priority 0 means it is offered the flags before any locomotion goal.
 *
 * <p>It also covers the case the owning goal cannot: an activity preempted by something more
 * important (sleep interrupting grooming) still plays its exit, with no goal left alive to hold it.
 *
 * <p>Holds no timing of its own — it releases the instant the animation stops, exactly like
 * {@link StaggerGoal}.
 */
public class AnimationLockGoal extends Goal {

    private final Mob mob;
    private final Animatable<?> animatable;

    public AnimationLockGoal(@NotNull Mob mob) {
        if (!(mob instanceof Animatable<?> a)) {
            throw new IllegalArgumentException(mob.getClass().getName() + " must implement Animatable");
        }
        this.mob = mob;
        this.animatable = a;
        // MOVE + LOOK only (not JUMP): a FloatGoal at the same priority keeps the JUMP flag, so a mob
        // locked while in water still bobs up instead of sinking. Same reasoning as StaggerGoal.
        this.setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        return this.animatable.animator().isMovementLocked();
    }

    @Override
    public boolean canContinueToUse() {
        return this.canUse();
    }

    /** Exit clips are short (5-20 ticks); on odd ticks vanilla only ticks goals that ask for it, and
     * losing half of them would let momentum carry through the settle. */
    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void start() {
        this.plant();
    }

    @Override
    public void tick() {
        this.plant();
    }

    private void plant() {
        this.mob.getNavigation().stop();
        // stop() only cancels the path; residual momentum would still carry the mob for several
        // blocks across a long exit clip, which is exactly the sliding this goal exists to prevent.
        // Vertical velocity is preserved so gravity and FloatGoal still work.
        Vec3 velocity = this.mob.getDeltaMovement();
        this.mob.setDeltaMovement(0.0, velocity.y, 0.0);
    }
}
