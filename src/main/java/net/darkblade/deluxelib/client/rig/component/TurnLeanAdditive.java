package net.darkblade.deluxelib.client.rig.component;

import net.darkblade.deluxelib.anim.IAnimateable;
import net.darkblade.deluxelib.client.rig.AnimContext;
import net.darkblade.deluxelib.client.rig.RigComponent;
import net.minecraft.client.model.HierarchicalModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;
import java.util.function.Function;

/**
 * Additive turn expressiveness driven by the HEADING GAP — the angle between where the steering
 * wants to point ({@code yRot}) and where the visible body actually points ({@code yBodyRot}).
 *
 * <p>Why the gap and not angular velocity: a well-tuned steering system completes a hard 180 in a
 * handful of ticks, so velocity is a sub-second spike that smoothing flattens into nothing. The
 * gap, in contrast, is tens of degrees and stays open for the whole manoeuvre — it IS the turn,
 * as a pose-sized signal. While the mob carves through the pivot the spine visibly coils toward
 * where it's going; when the body catches up the gap collapses and everything springs back.
 *
 * <p>The gap drives a damped SPRING (second-order, underdamped), not a lerp: the pose winds up
 * with momentum, overshoots a touch when the turn ends, and settles — classic follow-through /
 * overlapping action. Three mappings from the sprung gap to bones:
 * <ul>
 *   <li>{@code coil} — yaws a part INTO the turn (spine bending toward the new heading, the
 *       head-leads-body propagation made visible through the torso).</li>
 *   <li>{@code lag}  — yaws a part AGAINST the turn (inertia: the tail whips outboard).</li>
 *   <li>{@code bank} — rolls a part into the turn (a runner leaning through a corner).</li>
 * </ul>
 *
 * <p>The signal is gated by horizontal movement — a standing mob's yRot is not meaningful
 * steering (only its head is being driven), so the spring relaxes to neutral. Everything is
 * interpolated with partialTick and, like {@link LookAtAdditive}, the whole effect fades while
 * the animator blocks additives so authored clips keep the skeleton.
 */
@OnlyIn(Dist.CLIENT)
public final class TurnLeanAdditive<T extends LivingEntity, M extends HierarchicalModel<T>>
        implements RigComponent<T, M> {

    /** Substep ceiling for the spring integration — semi-implicit Euler at this stiffness is
     *  stable for small steps, so long frames (pauses, lag spikes) are chopped up. */
    private static final float MAX_STEP_SECONDS = 1.0f / 60.0f;
    private static final float FADE_RATE = 6.0f;
    /** Squared blocks/tick below which yRot isn't live steering (mob standing; the move control
     *  leaves yRot untouched and only the head is driven) — the spring is steered to neutral. */
    private static final double MOVING_THRESHOLD_SQR = 1.0E-4;

    private enum Motion { COIL, LAG, BANK }

    private record Entry<M>(Function<M, ModelPart> part, Motion motion, float factor, float maxDegrees) {}

    private static final class State {
        float pose;      // sprung heading gap, degrees; + = turning right
        float poseVel;   // spring velocity, degrees/second
        float weight = 1.0f;
        long  lastNanos = -1L;
    }

    private final WeakHashMap<T, State> entityStates = new WeakHashMap<>();
    private final List<Entry<M>> entries;
    private final float springFreqHz;
    private final float springDamping;
    private final float gapDeadzone;

    private TurnLeanAdditive(List<Entry<M>> entries, float springFreqHz, float springDamping,
                             float gapDeadzone) {
        this.entries = entries;
        this.springFreqHz = springFreqHz;
        this.springDamping = springDamping;
        this.gapDeadzone = gapDeadzone;
    }

    public static <T extends LivingEntity, M extends HierarchicalModel<T>>
    @NotNull Builder<T, M> builder() {
        return new Builder<>();
    }

    @Override
    public void apply(@NotNull T entity, @NotNull M model, @NotNull AnimContext ctx) {
        State state = this.entityStates.computeIfAbsent(entity, e -> new State());
        float dt = deltaSeconds(state);

        double dx = entity.getX() - entity.xo;
        double dz = entity.getZ() - entity.zo;
        boolean steering = dx * dx + dz * dz > MOVING_THRESHOLD_SQR;

        float target = 0.0f;
        if (steering) {
            float steerYaw = Mth.rotLerp(ctx.partialTick(), entity.yRotO, entity.getYRot());
            float bodyYaw  = Mth.rotLerp(ctx.partialTick(), entity.yBodyRotO, entity.yBodyRot);
            target = Mth.degreesDifference(bodyYaw, steerYaw); // + = turning right
            // Deadzone: path following holds a permanent few degrees of heading correction
            // (block-grid node kinks), and amplifying that into spine motion makes a straight
            // run read as wiggling. Real turns open the gap far beyond this.
            float mag = Math.abs(target) - this.gapDeadzone;
            target = mag <= 0.0f ? 0.0f : Math.copySign(mag, target);
        }

        // Semi-implicit Euler spring toward the gap, substepped for stability.
        float omega = (float) (2.0 * Math.PI * this.springFreqHz);
        float remaining = dt;
        while (remaining > 0.0f) {
            float h = Math.min(remaining, MAX_STEP_SECONDS);
            state.poseVel += (omega * omega * (target - state.pose)
                    - 2.0f * this.springDamping * omega * state.poseVel) * h;
            state.pose += state.poseVel * h;
            remaining -= h;
        }

        boolean blocked = entity instanceof IAnimateable<?> a && a.getAnimator().isAdditiveBlocked();
        float fadeAlpha = 1.0f - (float) Math.exp(-FADE_RATE * dt);
        state.weight = Mth.lerp(fadeAlpha, state.weight, blocked ? 0.0f : 1.0f);

        if (state.weight <= 0.001f || Math.abs(state.pose) < 0.05f) return;

        for (Entry<M> entry : this.entries) {
            float amount = Mth.clamp(state.pose * entry.factor, -entry.maxDegrees, entry.maxDegrees)
                    * state.weight;
            ModelPart part = entry.part.apply(model);
            switch (entry.motion) {
                // Signs: part yRot+ turns it right (matches entity yaw); pose+ is a right turn.
                // COIL bends with the turn; LAG swings against it; BANK is negative zRot for a
                // right turn because +X is the entity's LEFT in model space — tipping the left
                // flank up is the lean into a right corner.
                case COIL -> part.yRot += (float) Math.toRadians(amount);
                case LAG  -> part.yRot -= (float) Math.toRadians(amount);
                case BANK -> part.zRot -= (float) Math.toRadians(amount);
            }
        }
    }

    private static float deltaSeconds(@NotNull State state) {
        long now = System.nanoTime();
        if (state.lastNanos < 0) {
            state.lastNanos = now;
            return 0.0f;
        }
        float dt = (now - state.lastNanos) / 1_000_000_000.0f;
        state.lastNanos = now;
        return Mth.clamp(dt, 0.0f, 0.1f);
    }

    public static final class Builder<T extends LivingEntity, M extends HierarchicalModel<T>> {

        private final List<Entry<M>> entries = new ArrayList<>();
        private float springFreqHz  = 2.2f;
        private float springDamping = 0.6f;
        private float gapDeadzone   = 6.0f;

        /** Spring frequency (Hz) — the creature's apparent mass. ~2 Hz reads muscular; lower
         *  (~1.6-1.8) is heavier and more deliberate, the pose lingering after the turn; higher
         *  (3+) is twitchy and insect-like. Default 2.2. */
        public @NotNull Builder<T, M> springFrequency(float hz) {
            this.springFreqHz = hz;
            return this;
        }

        /** Damping ratio — the follow-through dial. Below 1 the pose overshoots when the turn
         *  ends and settles back: 0.6 is a discreet settle, 0.45 a clear single tail-bounce,
         *  0.3 two visible oscillations (theatrical). Under ~0.25 reads as jelly. Default 0.6. */
        public @NotNull Builder<T, M> springDamping(float ratio) {
            this.springDamping = ratio;
            return this;
        }

        /** Heading-gap degrees ignored before any pose is produced — filters the constant small
         *  corrections of path following so straight runs stay still. Default 6. */
        public @NotNull Builder<T, M> gapDeadzone(float degrees) {
            this.gapDeadzone = degrees;
            return this;
        }

        /** Spine lead-in: {@code part} yaws INTO the turn by {@code factor}° per degree of
         *  heading gap, capped at {@code maxDegrees}. Torso and neck; the visible C-curve. */
        public @NotNull Builder<T, M> coil(@NotNull Function<M, ModelPart> part, float factor, float maxDegrees) {
            this.entries.add(new Entry<>(part, Motion.COIL, factor, maxDegrees));
            return this;
        }

        /** Inertia lag: {@code part} yaws AGAINST the turn — tails and other trailing appendages.
         *  Chain it down segments (child adds on top of parent) so the whip arcs, not hinges. */
        public @NotNull Builder<T, M> lag(@NotNull Function<M, ModelPart> part, float factor, float maxDegrees) {
            this.entries.add(new Entry<>(part, Motion.LAG, factor, maxDegrees));
            return this;
        }

        /** Lean-in: {@code part} rolls into the turn. Typically the torso/root part. */
        public @NotNull Builder<T, M> bank(@NotNull Function<M, ModelPart> part, float factor, float maxDegrees) {
            this.entries.add(new Entry<>(part, Motion.BANK, factor, maxDegrees));
            return this;
        }

        public @NotNull TurnLeanAdditive<T, M> build() {
            return new TurnLeanAdditive<>(List.copyOf(this.entries), this.springFreqHz,
                    this.springDamping, this.gapDeadzone);
        }
    }
}
