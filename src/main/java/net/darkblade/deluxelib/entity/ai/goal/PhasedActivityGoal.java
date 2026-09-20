package net.darkblade.deluxelib.entity.ai.goal;

import net.darkblade.deluxelib.anim.Animatable;
import net.darkblade.deluxelib.anim.Animation;
import net.darkblade.deluxelib.anim.BaseAnimation;
import net.darkblade.deluxelib.anim.MobAnimator;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.EnumSet;

/**
 * Base class for an "activity" — a self-contained action with a beginning, a repeated middle and a
 * settle: drinking, grooming, eating, digging, an idle flourish. Runs the chain
 *
 * <pre>APPROACH (optional) -> ENTER (optional) -> LOOP x N -> exit -> done</pre>
 *
 * and holds its MOVE/LOOK flags for the whole thing, which is the part hand-written activity goals
 * routinely get wrong: releasing the flags the instant the state flag is cleared lets a stroll goal
 * claim MOVE while the settle clip is still on screen, and the mob slides along the ground wearing
 * the exit pose.
 *
 * <h4>Where the durations come from</h4>
 * Nowhere in the goal. The LOOP lasts {@code repeats × the registered length of the loop animation},
 * read from the {@link MobAnimator} — so the tick count can never drift out of sync with the clip
 * the way a hand-written {@code CLEAN_DURATION = 80} does. The ENTER phase ends when the animator
 * reports the enter clip has stopped ({@link #safetyCap(int)} is only a backstop in case it never
 * does), the same ground-truth approach {@link GuardedMeleeAttackGoal} uses for attack recovery.
 *
 * <h4>Who plays the exit</h4>
 * This goal fires the exit clip as its last act and then ends — it deliberately does <em>not</em>
 * hold on through it. Freezing the mob during exits is {@link AnimationLockGoal}'s job (mark the exit
 * clips with {@link BaseAnimation#locksMovement()}), so there is exactly one mechanism doing it and
 * the two can't fight over the MOVE flag. That also covers the case this goal cannot: an activity
 * preempted mid-loop by something more important still gets its settle.
 *
 * <h4>Typical subclass</h4>
 * <pre>{@code
 * public class CritterCleanGoal extends PhasedActivityGoal<DiverseCritter> {
 *     public CritterCleanGoal(DiverseCritter critter) {
 *         super(critter, "clean_enter", "clean_loop", "clean_exit");
 *         repeat(2, 4);
 *         chance(0.005F);
 *         cooldown(200, 400);
 *     }
 *     protected boolean shouldStart()   { return mob.hasLowHygiene() && ...; }
 *     protected void onActivityStart()  { mob.setCleaning(true); }
 *     protected void onActivityDone(boolean interrupted) {
 *         mob.setCleaning(false);
 *         if (!interrupted) mob.setHygiene(mob.maxHygiene());
 *     }
 * }
 * }</pre>
 *
 * @param <E> the entity type; must be a {@link Mob} that is {@link Animatable}
 */
public abstract class PhasedActivityGoal<E extends Mob & Animatable<E>> extends Goal {

    public enum Phase {
        /** Walking to {@link #approachTarget()}. Skipped unless {@link #approach} was configured. */
        APPROACH,
        /** The one-shot lead-in is playing. Skipped when the chain has no enter clip. */
        ENTER,
        /** The looping middle, running for its configured number of repeats. */
        LOOP,
        /** Not running. */
        DONE
    }

    private static final int REPATH_INTERVAL = 20;

    protected final E mob;

    private final @Nullable String defaultEnter;
    private final String defaultLoop;
    private final @Nullable String defaultExit;

    // --- configuration, set from the subclass constructor ---
    private int minRepeats = 1;
    private int maxRepeats = 1;
    private boolean loopIndefinitely = false;
    private int minCooldown = 0;
    private int maxCooldown = 0;
    private float startChance = 1.0F;
    private float approachReach = -1.0F;
    private double approachSpeed = 1.0D;
    private int approachTimeoutTicks = 400;
    private int safetyCapTicks = 200;
    private boolean exitOnInterrupt = true;

    // --- runtime ---
    private Phase phase = Phase.DONE;
    private @Nullable String enterAnim;
    private String loopAnim;
    private @Nullable String exitAnim;
    private int phaseTicks;
    private int loopTicksLeft;
    private int loopCycleLength = 1;
    private int ticksToNextCycle;
    private int cooldownTicks;
    private int repathCooldown;
    private boolean interrupted;

    /**
     * @param enter one-shot lead-in, or {@code null} to start straight in the loop
     * @param loop  the repeating middle — required
     * @param exit  one-shot settle, or {@code null} for a hard cut
     */
    protected PhasedActivityGoal(@NotNull E mob, @Nullable String enter, @NotNull String loop,
                                 @Nullable String exit) {
        this.mob = mob;
        this.defaultEnter = enter;
        this.defaultLoop = loop;
        this.defaultExit = exit;
        this.loopAnim = loop;
        this.setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP));
    }

    // ------------------------------------------------------------------
    // Configuration — call these from the subclass constructor
    // ------------------------------------------------------------------

    /** How many times the loop clip plays, picked at random in {@code [min, max]} each run. */
    protected final void repeat(int min, int max) {
        this.minRepeats = Math.max(1, min);
        this.maxRepeats = Math.max(this.minRepeats, max);
        this.loopIndefinitely = false;
    }

    /**
     * The loop runs for as long as {@link #shouldContinue()} holds instead of a fixed number of
     * repetitions, and its ending counts as a normal completion rather than an interruption.
     *
     * <p>For activities whose length is decided by something else entirely: sitting because the
     * owner said so, sleeping until dawn, any state held by an external flag. {@link #onLoopCycle()}
     * still fires once per pass of the clip, so per-cycle effects keep working.
     */
    protected final void repeatIndefinitely() {
        this.loopIndefinitely = true;
    }

    /**
     * Ticks before this activity may start again, picked at random in {@code [min, max]}.
     *
     * <p>Counted in {@link #canUse()} calls, and {@code Mob.serverAiStep} only runs the goal
     * selector's evaluation pass on even ticks — so a cooldown of 200 is roughly 400 game ticks of
     * wall time. That is the same arithmetic the hand-written goals already used, so numbers ported
     * from them keep their current feel; just don't read them as seconds.
     */
    protected final void cooldown(int min, int max) {
        this.minCooldown = Math.max(0, min);
        this.maxCooldown = Math.max(this.minCooldown, max);
    }

    /** Probability, per {@link #canUse()} call, that {@link #shouldStart()} is even consulted. Same
     * every-other-tick caveat as {@link #cooldown}. */
    protected final void chance(float perTick) {
        this.startChance = perTick;
    }

    /** Enables the APPROACH phase: walk to {@link #approachTarget()} until within {@code reach}. */
    protected final void approach(float reach, double speed) {
        this.approachReach = reach;
        this.approachSpeed = speed;
    }

    /** Give-up time for the APPROACH phase. Default 400 ticks. */
    protected final void approachTimeout(int ticks) {
        this.approachTimeoutTicks = ticks;
    }

    /** Backstop for the ENTER phase in case the animator never reports the clip stopped. Default 200. */
    protected final void safetyCap(int ticks) {
        this.safetyCapTicks = ticks;
    }

    /** Whether an activity cut short still plays its exit clip. Default {@code true}. */
    protected final void exitOnInterrupt(boolean value) {
        this.exitOnInterrupt = value;
    }

    // ------------------------------------------------------------------
    // Hooks for the subclass
    // ------------------------------------------------------------------

    /** Whether the activity may begin now. Called on the server only, already past the cooldown and
     * chance rolls. This is the right place to run a block scan and cache its result for
     * {@link #approachTarget()}. */
    protected abstract boolean shouldStart();

    /** Checked every tick in every phase; returning {@code false} ends the activity early, counting
     * as interrupted. */
    protected boolean shouldContinue() {
        return true;
    }

    /** Where to walk during APPROACH, or {@code null} if there is nothing to walk to (which also
     * aborts the activity once it has started). Ignored unless {@link #approach} was configured. */
    protected @Nullable Vec3 approachTarget() {
        return null;
    }

    /** Keep looking at {@link #approachTarget()} for the whole activity. Default {@code false}. */
    protected boolean faceTarget() {
        return false;
    }

    /** Which clips to use this run, as {@code {enter, loop, exit}} — override to pick among several
     * variants (the idle flourishes: stand up, sniff, sit, lie down). Called once, in
     * {@link #start()}. Entries 0 and 2 may be {@code null}. */
    protected String @NotNull [] chooseChain() {
        return new String[]{this.defaultEnter, this.defaultLoop, this.defaultExit};
    }

    /** Fired when the ENTER phase begins — i.e. once the mob is actually in place, not when it
     * starts walking there. Set the synced activity flag here. */
    protected void onActivityStart() {
    }

    /** Fired once at the start of every loop repetition: a sip, a bite, a scratch. */
    protected void onLoopCycle() {
    }

    /** Fired every tick while the activity runs, in all phases. Escape hatch for anything bespoke —
     * forcing body yaw, spawning particles, re-validating a block. */
    protected void tickActivity() {
    }

    /** Fired exactly once when the activity ends, whatever the reason. {@code interrupted} is
     * {@code false} only when the loop ran its full repeat count — so rewards gated on it aren't
     * handed out for an action that was cut short. */
    protected void onActivityDone(boolean interrupted) {
    }

    // ------------------------------------------------------------------
    // Introspection — for animation play conditions
    // ------------------------------------------------------------------

    public final @NotNull Phase phase() {
        return this.phase;
    }

    public final boolean isActive() {
        return this.phase != Phase.DONE;
    }

    // ------------------------------------------------------------------
    // Goal lifecycle — closed
    // ------------------------------------------------------------------

    @Override
    public final boolean canUse() {
        if (this.mob.level().isClientSide()) {
            return false;
        }
        if (this.cooldownTicks > 0) {
            this.cooldownTicks--;
            return false;
        }
        if (this.startChance < 1.0F && this.mob.getRandom().nextFloat() >= this.startChance) {
            return false;
        }
        return this.shouldStart();
    }

    @Override
    public final boolean canContinueToUse() {
        return this.phase != Phase.DONE;
    }

    /**
     * Mandatory: {@code Mob.serverAiStep} only runs the full {@code GoalSelector.tick()} on even
     * ticks, and on odd ticks it ticks solely the goals that ask for every tick. Without this the
     * loop repeat counter would advance at half speed and drift away from the animation it is
     * supposed to be measuring.
     */
    @Override
    public final boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public final void start() {
        String[] chain = this.chooseChain();
        this.enterAnim = chain.length > 0 ? chain[0] : null;
        this.loopAnim = chain.length > 1 && chain[1] != null ? chain[1] : this.defaultLoop;
        this.exitAnim = chain.length > 2 ? chain[2] : null;

        this.interrupted = false;
        this.phaseTicks = 0;
        this.repathCooldown = 0;
        this.mob.getNavigation().stop();

        if (this.approachReach > 0.0F && this.approachTarget() != null) {
            this.phase = Phase.APPROACH;
        } else {
            this.beginEnter();
        }
    }

    @Override
    public final void tick() {
        if (this.phase == Phase.DONE) {
            return;
        }
        if (!this.shouldContinue()) {
            // For an indefinite loop the condition dropping IS the natural end, so it doesn't count
            // as an interruption. Anywhere else (aborted approach, aborted lead-in) it does.
            this.finish(!this.loopIndefinitely || this.phase != Phase.LOOP);
            return;
        }

        this.tickActivity();

        switch (this.phase) {
            case APPROACH -> this.tickApproach();
            case ENTER -> this.tickEnter();
            case LOOP -> this.tickLoop();
            case DONE -> { }
        }

        this.phaseTicks++;
    }

    @Override
    public final void stop() {
        this.finish(true);              // no-op when the activity already finished on its own
        this.onActivityDone(this.interrupted);
        this.cooldownTicks = this.minCooldown
                + (this.maxCooldown > this.minCooldown
                        ? this.mob.getRandom().nextInt(this.maxCooldown - this.minCooldown + 1) : 0);
        this.phaseTicks = 0;
        this.loopTicksLeft = 0;
        this.ticksToNextCycle = 0;
        this.repathCooldown = 0;
    }

    // ------------------------------------------------------------------
    // Phases
    // ------------------------------------------------------------------

    private void tickApproach() {
        Vec3 target = this.approachTarget();
        if (target == null) {
            this.finish(true);
            return;
        }
        if (this.faceTarget()) {
            this.mob.getLookControl().setLookAt(target.x, target.y, target.z);
        }
        if (this.mob.distanceToSqr(target) <= (double) (this.approachReach * this.approachReach)) {
            this.beginEnter();
            return;
        }
        if (this.phaseTicks >= this.approachTimeoutTicks) {
            this.finish(true);
            return;
        }
        if (this.repathCooldown-- <= 0) {
            this.repathCooldown = REPATH_INTERVAL;
            if (!this.mob.getNavigation().moveTo(target.x, target.y, target.z, this.approachSpeed)) {
                this.finish(true);      // unreachable — don't stall until the timeout
            }
        }
    }

    private void tickEnter() {
        this.plant();
        this.lookAtTargetIfRequested();
        // Ground truth first, tick cap only as a backstop — see the class javadoc.
        if (this.enterAnim == null
                || !this.mob.animator().isPlaying(this.enterAnim)
                || this.phaseTicks >= this.safetyCapTicks) {
            this.beginLoop();
        }
    }

    private void tickLoop() {
        this.plant();
        this.lookAtTargetIfRequested();
        if (this.ticksToNextCycle <= 0) {
            this.ticksToNextCycle = this.loopCycleLength;
            this.onLoopCycle();
        }
        this.ticksToNextCycle--;
        if (this.loopIndefinitely) {
            return;                     // only shouldContinue() ends this one
        }
        if (--this.loopTicksLeft <= 0) {
            this.finish(false);         // ran to completion
        }
    }

    private void beginEnter() {
        this.phase = Phase.ENTER;
        this.phaseTicks = 0;
        this.plant();
        this.onActivityStart();
        if (this.enterAnim == null) {
            this.beginLoop();
            return;
        }
        this.play(this.enterAnim);
    }

    private void beginLoop() {
        this.phase = Phase.LOOP;
        this.phaseTicks = 0;
        this.loopCycleLength = Math.max(1, this.durationTicks(this.loopAnim));
        int repeats = this.minRepeats
                + (this.maxRepeats > this.minRepeats
                        ? this.mob.getRandom().nextInt(this.maxRepeats - this.minRepeats + 1) : 0);
        this.loopTicksLeft = repeats * this.loopCycleLength;
        this.ticksToNextCycle = 0;      // first repetition fires on the next tick
        this.play(this.loopAnim);
    }

    /** Ends the activity: fires the exit clip and marks the goal finished. The goal selector stops
     * it on its next pass, which is where {@link #onActivityDone} runs. Safe to call twice. */
    private void finish(boolean wasInterrupted) {
        if (this.phase == Phase.DONE) {
            return;
        }
        // An exit clip exists to come back from the activity's pose. Bailing out of APPROACH means
        // that pose was never struck: beginEnter() — and with it onActivityStart() and the enter
        // clip — never ran. Playing the exit there shows the mob settling out of a pose it never
        // held, which reads as a pop into the activity followed by a correction. Every approach
        // goal hit this whenever its target turned out to be unreachable, the repath failed, or the
        // approach timed out.
        boolean poseWasStruck = this.phase != Phase.APPROACH;
        this.phase = Phase.DONE;
        this.interrupted = wasInterrupted;
        if (poseWasStruck && this.exitAnim != null && (!wasInterrupted || this.exitOnInterrupt)) {
            this.play(this.exitAnim);
        }
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private void plant() {
        this.mob.getNavigation().stop();
        Vec3 velocity = this.mob.getDeltaMovement();
        this.mob.setDeltaMovement(0.0, velocity.y, 0.0);
    }

    private void lookAtTargetIfRequested() {
        if (!this.faceTarget()) {
            return;
        }
        Vec3 target = this.approachTarget();
        if (target != null) {
            this.mob.getLookControl().setLookAt(target.x, target.y, target.z);
        }
    }

    private void play(@NotNull String name) {
        MobAnimator<E> animator = this.mob.animator();
        animator.play(animator.getByName(name));
    }

    private int durationTicks(@NotNull String name) {
        Animation animation = this.mob.animator().getByName(name);
        return animation instanceof BaseAnimation base ? base.getDuration() : 20;
    }
}
