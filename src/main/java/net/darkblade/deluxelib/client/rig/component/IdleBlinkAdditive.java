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

import java.util.List;
import java.util.WeakHashMap;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Procedural blinking: squashes the given eye bones on Y at irregular intervals.
 *
 * <p>Separate from {@link IdleHeadAdditive} on purpose. Blinking is the face, not the head, and
 * folding it in would make that component's name a lie — they share a gate and nothing else.
 *
 * <p>Squashes {@code yScale} rather than hiding the part, so anything else reading that scale
 * follows along for free. On the Copper Owl that is what makes the eye glow blink with the eye: its
 * render layer already modulates halo size and alpha by the eye bone's {@code yScale}.
 *
 * <p>Intervals are irregular and a blink is sometimes doubled, because evenly spaced blinks read as
 * a metronome — which is worse than not blinking at all.
 *
 * <p>Meant for states where no keyframe clip is driving the eyes. Gate it accordingly: a clip that
 * animates eye scale would fight this one.
 */
public final class IdleBlinkAdditive<T extends LivingEntity, M extends HierarchicalModel<T>>
        implements RigComponent<T, M> {

    /** How far the eye squashes. Not 0: a fully collapsed bone can drop to a degenerate quad and
     *  flicker, and a sliver of eye left over reads better anyway. */
    private static final float CLOSED_SCALE = 0.1f;

    /** Full close-and-open, in ticks. 3 = 0.15 s. */
    private static final float BLINK_TICKS = 3.0f;

    /** Gap between blinks, in ticks. 40-120 = 2-6 s. */
    private static final float GAP_MIN_TICKS = 40.0f;
    private static final float GAP_MAX_TICKS = 120.0f;

    /** Chance a blink is immediately followed by a second one. */
    private static final float P_DOUBLE = 0.25f;
    private static final float DOUBLE_GAP_TICKS = 4.0f;

    private static final class State {
        final RandomSource random = RandomSource.create();
        boolean scheduled;
        boolean blinking;
        boolean doublePending;
        float blinkStartTicks;
        float nextBlinkTicks;
    }

    private final WeakHashMap<MobAnimator<?>, State> animatorStates = new WeakHashMap<>();
    private final List<Function<M, ModelPart>> eyeSelectors;
    private final Predicate<T> gate;

    public IdleBlinkAdditive(@NotNull List<Function<M, ModelPart>> eyeSelectors,
                             @NotNull Predicate<T> gate) {
        this.eyeSelectors = List.copyOf(eyeSelectors);
        this.gate = gate;
    }

    @Override
    public void apply(@NotNull T entity, @NotNull M model, @NotNull AnimContext ctx) {
        // D2: 26.1 lee el animador del render state porque setupAnim ya no recibe la entidad.
        // Aqui si la recibe, asi que sale directamente de ella.
        MobAnimator<?> animator = entity instanceof Animatable<?> a ? a.animator() : null;
        if (animator == null) return;
        if (!this.gate.test(entity)) return;

        State state = this.animatorStates.computeIfAbsent(animator, a -> new State());
        float age = ctx.ageInTicks();

        if (!state.scheduled) {
            state.scheduled = true;
            state.nextBlinkTicks = age + gapTicks(state);
            return;
        }

        if (!state.blinking) {
            if (age < state.nextBlinkTicks) return;
            state.blinking = true;
            state.blinkStartTicks = age;
            if (!state.doublePending) {
                state.doublePending = state.random.nextFloat() < P_DOUBLE;
            }
        }

        float t = (age - state.blinkStartTicks) / BLINK_TICKS;
        if (t >= 1.0f) {
            state.blinking = false;
            if (state.doublePending) {
                state.doublePending = false;
                state.nextBlinkTicks = age + DOUBLE_GAP_TICKS;
            } else {
                state.nextBlinkTicks = age + gapTicks(state);
            }
            return;
        }

        // Triangle: shut and open again over the same span. A lid spends no time held closed.
        float closed = 1.0f - Math.abs(t * 2.0f - 1.0f);
        float scale = Mth.lerp(closed, 1.0f, CLOSED_SCALE);

        for (Function<M, ModelPart> selector : this.eyeSelectors) {
            selector.apply(model).yScale *= scale;
        }
    }

    private static float gapTicks(@NotNull State state) {
        return Mth.lerp(state.random.nextFloat(), GAP_MIN_TICKS, GAP_MAX_TICKS);
    }
}
