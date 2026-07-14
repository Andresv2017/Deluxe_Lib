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

import java.util.List;
import java.util.WeakHashMap;
import java.util.function.Function;

@OnlyIn(Dist.CLIENT)
public final class LookAtAdditive<T extends LivingEntity, M extends HierarchicalModel<T>>
        implements RigComponent<T, M> {

    private static final float FADE_RATE = 6.0f;

    /** One bone in a look-at chain: it receives {@code share} of the total look yaw/pitch.
     *  Spine distribution — splitting the look angle down head → neck → chest instead of dumping
     *  it all on one bone — is what turns a robotic swivel into an organic S-curve, and it makes
     *  "head turns first, body follows" emerge by itself: while the body still points the old
     *  way the head-to-body angle is huge, so the whole chain is bent toward the target; as the
     *  body swings around the angle shrinks and the chain straightens out link by link. */
    public record Link<M>(Function<M, ModelPart> part, float share) {}

    public static <M> @NotNull Link<M> link(@NotNull Function<M, ModelPart> part, float share) {
        return new Link<>(part, share);
    }

    private static final class State {
        float weight   = 1.0f;
        long lastNanos = -1L;
    }

    private final WeakHashMap<T, State> entityStates = new WeakHashMap<>();
    private final List<Link<M>> links;
    private final float maxYaw;
    private final float maxPitch;

    public LookAtAdditive(@NotNull Function<M, ModelPart> headSelector, float maxYaw, float maxPitch) {
        this(List.of(new Link<>(headSelector, 1.0f)), maxYaw, maxPitch);
    }

    /** @param maxYaw/@param maxPitch total budget across the whole chain (links share it). */
    public LookAtAdditive(@NotNull List<Link<M>> links, float maxYaw, float maxPitch) {
        this.links    = List.copyOf(links);
        this.maxYaw   = maxYaw;
        this.maxPitch = maxPitch;
    }

    @Override
    public void apply(@NotNull T entity, @NotNull M model, @NotNull AnimContext ctx) {
        State state = this.entityStates.computeIfAbsent(entity, e -> new State());

        float dt      = deltaSeconds(state);
        boolean blocked = entity instanceof IAnimateable<?> a && a.getAnimator().isAdditiveBlocked();
        float target  = blocked ? 0.0f : 1.0f;
        float alpha   = 1.0f - (float) Math.exp(-FADE_RATE * dt);
        state.weight  = Mth.lerp(alpha, state.weight, target);

        if (state.weight <= 0.001f) return;

        float yawDelta   = Mth.clamp(ctx.headYaw(),   -this.maxYaw,   this.maxYaw);
        float pitchDelta = Mth.clamp(ctx.headPitch(), -this.maxPitch, this.maxPitch);

        for (Link<M> link : this.links) {
            ModelPart part = link.part().apply(model);
            part.yRot += (float) Math.toRadians(yawDelta   * link.share()) * state.weight;
            part.xRot += (float) Math.toRadians(pitchDelta * link.share()) * state.weight;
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
}
