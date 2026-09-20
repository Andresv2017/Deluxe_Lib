package net.darkblade.deluxelib.client.rig.component;

import net.darkblade.deluxelib.anim.Animatable;
import net.darkblade.deluxelib.anim.MobAnimator;
import net.darkblade.deluxelib.client.rig.AnimContext;
import net.darkblade.deluxelib.client.rig.RigComponent;
import net.minecraft.client.model.HierarchicalModel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import org.jetbrains.annotations.NotNull;

import java.util.WeakHashMap;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Idle head motion: sharp turns and curious tilts separated by long stillness, the way an owl
 * behaves on a perch. Purely procedural — no clips, no assets.
 *
 * <p>The whole effect lives in the ratio between the two phases. {@code HOLD} keeps the current
 * pose for seconds; {@code MOVE} snaps to the next one in a fraction of one. Real owls are
 * motionless the vast majority of the time and then flick; bring those two durations closer and it
 * stops reading as an owl and starts reading as a pigeon bobbing.
 *
 * <p>The repertoire is weighted rather than uniform, and includes a "back to neutral" case on
 * purpose: without it the head drifts and can end up parked at a permanently odd angle, which is
 * what makes procedural idles look broken after a minute of watching.
 *
 * <p>Gated by a predicate on the render state, so the component stays generic — it never learns
 * what a perch is. Fades in and out with the gate instead of cutting, using the same weight ramp as
 * {@link LookAtAdditive}.
 */
public final class IdleHeadAdditive<T extends LivingEntity, M extends HierarchicalModel<T>>
        implements RigComponent<T, M> {

    private static final float FADE_RATE = 6.0f;

    /** Stillness between moves, in ticks. 24-90 = 1.2-4.5 s. */
    private static final float HOLD_MIN_TICKS = 24.0f;
    private static final float HOLD_MAX_TICKS = 90.0f;

    /** Duration of a move, in ticks. 2-4 = 0.10-0.20 s: this is the snap. */
    private static final float MOVE_MIN_TICKS = 2.0f;
    private static final float MOVE_MAX_TICKS = 4.0f;

    /** Repertoire cutoffs on a 0..1 roll. 40% small yaw, 25% wide yaw, 20% tilt, 15% neutral. */
    private static final float P_SMALL_YAW = 0.40f;
    private static final float P_WIDE_YAW = 0.65f;
    private static final float P_TILT = 0.85f;

    private static final float SMALL_YAW_DEG = 15.0f;
    private static final float WIDE_YAW_MIN_DEG = 40.0f;
    private static final float WIDE_YAW_MAX_DEG = 55.0f;
    private static final float TILT_MIN_DEG = 15.0f;
    private static final float TILT_MAX_DEG = 25.0f;

    /** Breathing drift laid over the held pose so stillness reads as alive rather than paused.
     *
     *  <p>Holds run up to four and a half seconds, and a mathematically exact freeze that long looks
     *  like the game stopped, not like an alert bird. This is small enough that nobody sees it move
     *  and large enough that nobody sees it frozen.
     *
     *  <p>The two periods are deliberately not multiples of each other: matched periods would make
     *  the pair close a visible loop and the head would trace a little circle. */
    private static final float BREATH_YAW_DEG = 1.5f;
    private static final float BREATH_YAW_PERIOD_TICKS = 74.0f;   // ~3.7 s
    private static final float BREATH_ROLL_DEG = 1.0f;
    private static final float BREATH_ROLL_PERIOD_TICKS = 106.0f; // ~5.3 s

    /** Chance a move is followed by a short pause and a second gesture instead of the usual long
     *  hold. Breaks up the metronome of gesture-pause-gesture-pause. */
    private static final float P_CHAIN = 0.30f;
    private static final float CHAIN_HOLD_MIN_TICKS = 4.0f;
    private static final float CHAIN_HOLD_MAX_TICKS = 12.0f;

    private static final float TWO_PI = (float) (Math.PI * 2.0);

    private static final class State {
        final RandomSource random = RandomSource.create();
        float weight = 0.0f;
        long lastNanos = -1L;

        boolean scheduled;
        boolean moving;
        boolean chainPending;

        float fromYaw, fromRoll;
        float curYaw, curRoll;
        float toYaw, toRoll;

        float moveStartTicks;
        float moveDurationTicks = 1.0f;
        float nextChangeTicks;
    }

    // Keyed by the per-entity MobAnimator, like LookAtAdditive: in 26.1 the model no longer sees the
    // entity, and this needs memory between frames or the idle would restart every frame.
    private final WeakHashMap<MobAnimator<?>, State> animatorStates = new WeakHashMap<>();
    private final Function<M, ModelPart> headSelector;
    private final Predicate<T> gate;

    public IdleHeadAdditive(@NotNull Function<M, ModelPart> headSelector,
                            @NotNull Predicate<T> gate) {
        this.headSelector = headSelector;
        this.gate = gate;
    }

    @Override
    public void apply(@NotNull T entity, @NotNull M model, @NotNull AnimContext ctx) {
        // D2: 26.1 lee el animador del render state porque setupAnim ya no recibe la entidad.
        // Aqui si la recibe, asi que sale directamente de ella.
        MobAnimator<?> animator = entity instanceof Animatable<?> a ? a.animator() : null;
        if (animator == null) return;
        State state = this.animatorStates.computeIfAbsent(animator, a -> new State());

        boolean active = this.gate.test(entity) && !animator.isAdditiveBlocked();

        float dt = deltaSeconds(state);
        float alpha = 1.0f - (float) Math.exp(-FADE_RATE * dt);
        state.weight = Mth.lerp(alpha, state.weight, active ? 1.0f : 0.0f);

        float age = ctx.ageInTicks();
        if (active) {
            advance(state, age);
        }
        if (state.weight <= 0.001f) return;

        // Breathing rides on top of everything, the move included: a perfectly clean interpolation
        // reads as mechanical even while it is happening.
        float breathYaw = BREATH_YAW_DEG * Mth.sin(age * TWO_PI / BREATH_YAW_PERIOD_TICKS);
        float breathRoll = BREATH_ROLL_DEG * Mth.sin(age * TWO_PI / BREATH_ROLL_PERIOD_TICKS);

        ModelPart head = this.headSelector.apply(model);
        head.yRot += (float) Math.toRadians(state.curYaw + breathYaw) * state.weight;
        head.zRot += (float) Math.toRadians(state.curRoll + breathRoll) * state.weight;
    }

    /**
     * Runs the HOLD/MOVE machine off game time rather than wall-clock.
     *
     * <p>Deliberately different from {@link LookAtAdditive}, which measures with
     * {@code System.nanoTime()}. Two reasons: on game time the head stops while the game is paused
     * (wall-clock would keep it swivelling in the pause menu), and since {@code ageInTicks} is
     * per-entity, two mobs desynchronise on their own without seeding anything.
     */
    private static void advance(@NotNull State state, float ageInTicks) {
        if (!state.scheduled) {
            state.scheduled = true;
            state.nextChangeTicks = ageInTicks + holdTicks(state);
            return;
        }

        if (state.moving) {
            float t = (ageInTicks - state.moveStartTicks) / state.moveDurationTicks;
            if (t >= 1.0f) {
                state.curYaw = state.toYaw;
                state.curRoll = state.toRoll;
                state.moving = false;
                state.chainPending = state.random.nextFloat() < P_CHAIN;
                state.nextChangeTicks = ageInTicks
                        + (state.chainPending ? chainHoldTicks(state) : holdTicks(state));
                return;
            }
            // Ease-out cubic: fast off the mark, settles into place. No overshoot on purpose — an owl
            // is precise, and a bounce would turn it into a cartoon.
            float e = 1.0f - (1.0f - t) * (1.0f - t) * (1.0f - t);
            state.curYaw = Mth.lerp(e, state.fromYaw, state.toYaw);
            state.curRoll = Mth.lerp(e, state.fromRoll, state.toRoll);
            return;
        }

        // The schedule can be stale when the gate has been off for a while (the machine only advances
        // while active), so this fires on the first frame back. That is wanted: the mob makes a head
        // move right as it settles, and the weight ramp fades it in rather than snapping.
        if (ageInTicks >= state.nextChangeTicks) {
            pickTarget(state);
            state.fromYaw = state.curYaw;
            state.fromRoll = state.curRoll;
            state.moveStartTicks = ageInTicks;
            state.moveDurationTicks = Mth.lerp(state.random.nextFloat(), MOVE_MIN_TICKS, MOVE_MAX_TICKS);
            state.moving = true;
        }
    }

    /**
     * Picks the next pose from the weighted repertoire.
     *
     * <p>Magnitude and sign are drawn separately. Drawing the angle uniformly across the full signed
     * range instead would let the wide-turn case produce tiny turns, collapsing it into the
     * small-adjust case and flattening the repertoire into one move.
     *
     * <p>Yaw moves zero the roll rather than leaving it: the alternation stays legible and tilts
     * cannot compound across several moves into a permanent lean.
     *
     * <p>A chained follow-up is restricted to the two small gestures. Two wide turns back to back
     * with barely a pause between them read as a spasm, not as liveliness.
     */
    private static void pickTarget(@NotNull State state) {
        if (state.chainPending) {
            state.chainPending = false;
            if (state.random.nextBoolean()) {
                state.toYaw = signed(state, SMALL_YAW_DEG, SMALL_YAW_DEG);
                state.toRoll = 0.0f;
            } else {
                state.toYaw = state.curYaw;
                state.toRoll = signed(state, TILT_MIN_DEG, TILT_MAX_DEG);
            }
            return;
        }

        float roll = state.random.nextFloat();
        if (roll < P_SMALL_YAW) {
            state.toYaw = signed(state, SMALL_YAW_DEG, SMALL_YAW_DEG);
            state.toRoll = 0.0f;
        } else if (roll < P_WIDE_YAW) {
            state.toYaw = signed(state, WIDE_YAW_MIN_DEG, WIDE_YAW_MAX_DEG);
            state.toRoll = 0.0f;
        } else if (roll < P_TILT) {
            state.toYaw = state.curYaw;
            state.toRoll = signed(state, TILT_MIN_DEG, TILT_MAX_DEG);
        } else {
            state.toYaw = 0.0f;
            state.toRoll = 0.0f;
        }
    }

    private static float signed(@NotNull State state, float minDeg, float maxDeg) {
        float magnitude = Mth.lerp(state.random.nextFloat(), minDeg, maxDeg);
        return state.random.nextBoolean() ? magnitude : -magnitude;
    }

    private static float holdTicks(@NotNull State state) {
        return Mth.lerp(state.random.nextFloat(), HOLD_MIN_TICKS, HOLD_MAX_TICKS);
    }

    private static float chainHoldTicks(@NotNull State state) {
        return Mth.lerp(state.random.nextFloat(), CHAIN_HOLD_MIN_TICKS, CHAIN_HOLD_MAX_TICKS);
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
}
