package net.darkblade.deluxelib.entity.ai.goal;

import net.darkblade.deluxelib.anim.Animatable;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import org.jetbrains.annotations.NotNull;

import java.util.EnumSet;

/**
 * Freezes a mob while it is staggered (stance broken). Register at the top priority (0) so it
 * preempts the combat/locomotion goals via their shared MOVE/LOOK flags — the mob stops navigating
 * and stops tracking its target for the duration of the stagger animation, leaving it open.
 *
 * <p>Purely gated on {@link net.darkblade.deluxelib.anim.MobAnimator#isStaggering()}; it holds no
 * timing of its own, so it releases the instant the stagger animation's window ends and the normal
 * goals resume. Reusable by any {@link Animatable} {@link Mob}, not just guarding ones.
 */
public class StaggerGoal extends Goal {

    private final Mob mob;
    private final Animatable<?> animatable;

    public StaggerGoal(@NotNull Mob mob) {
        if (!(mob instanceof Animatable<?> a)) {
            throw new IllegalArgumentException(mob.getClass().getName() + " must implement Animatable");
        }
        this.mob = mob;
        this.animatable = a;
        // MOVE + LOOK only (not JUMP): a FloatGoal at the same priority keeps the JUMP flag, so a
        // mob staggered in water still bobs up instead of sinking while frozen.
        this.setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        return this.animatable.animator().isStaggering();
    }

    @Override
    public boolean canContinueToUse() {
        return this.canUse();
    }

    @Override
    public void start() {
        this.mob.getNavigation().stop();
    }

    @Override
    public void tick() {
        // Held stunned: no movement, no look tracking, until isStaggering() flips off.
        this.mob.getNavigation().stop();
    }
}
