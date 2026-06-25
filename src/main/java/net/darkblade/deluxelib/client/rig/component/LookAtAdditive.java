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

import java.util.WeakHashMap;
import java.util.function.Function;

@OnlyIn(Dist.CLIENT)
public final class LookAtAdditive<T extends LivingEntity, M extends HierarchicalModel<T>>
        implements RigComponent<T, M> {

    private static final float FADE_RATE = 6.0f;

    private static final class State {
        float weight   = 1.0f;
        long lastNanos = -1L;
    }

    private final WeakHashMap<T, State> entityStates = new WeakHashMap<>();
    private final Function<M, ModelPart> headSelector;
    private final float maxYaw;
    private final float maxPitch;

    public LookAtAdditive(@NotNull Function<M, ModelPart> headSelector, float maxYaw, float maxPitch) {
        this.headSelector = headSelector;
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

        ModelPart head   = this.headSelector.apply(model);
        float yawDelta   = Mth.clamp(ctx.headYaw(),   -this.maxYaw,   this.maxYaw);
        float pitchDelta = Mth.clamp(ctx.headPitch(), -this.maxPitch, this.maxPitch);

        head.yRot += (float) Math.toRadians(yawDelta)   * state.weight;
        head.xRot += (float) Math.toRadians(pitchDelta) * state.weight;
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
