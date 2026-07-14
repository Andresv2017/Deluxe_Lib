package net.darkblade.deluxelib.client.rig;

import net.darkblade.deluxelib.client.model.ModelUtils;
import net.darkblade.deluxelib.client.rig.component.KeyframeBlend;
import net.darkblade.deluxelib.client.rig.component.LookAtAdditive;
import net.darkblade.deluxelib.client.rig.component.TurnLeanAdditive;
import net.minecraft.client.model.HierarchicalModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

@OnlyIn(Dist.CLIENT)
public final class Rig<T extends LivingEntity, M extends HierarchicalModel<T>> {

    private final List<RigComponent<T, M>> components;

    private Rig(List<RigComponent<T, M>> components) {
        this.components = components;
    }

    public void apply(@NotNull T entity, @NotNull M model, @NotNull AnimContext ctx) {
        for (RigComponent<T, M> component : this.components) {
            component.apply(entity, model, ctx);
        }
    }

    public static <T extends LivingEntity, M extends HierarchicalModel<T>>
    @NotNull Builder<T, M> builder() {
        return new Builder<>();
    }

    public static final class Builder<T extends LivingEntity, M extends HierarchicalModel<T>> {

        private final List<RigComponent<T, M>> components = new ArrayList<>();

        public @NotNull Builder<T, M> add(@NotNull RigComponent<T, M> component) {
            this.components.add(component);
            return this;
        }

        public @NotNull Builder<T, M> resetPoses() {
            return this.add((entity, model, ctx) -> ModelUtils.resetPoses(model));
        }

        public @NotNull Builder<T, M> keyframeBlend(long blendDurationMs, int layer) {
            return this.add(new KeyframeBlend<>(blendDurationMs, layer));
        }

        public @NotNull Builder<T, M> keyframeBlend() {
            return this.keyframeBlend(200L, 0);
        }

        public @NotNull Builder<T, M> lookAt(@NotNull Function<M, ModelPart> headSelector,
                                              float maxYaw, float maxPitch) {
            return this.add(new LookAtAdditive<>(headSelector, maxYaw, maxPitch));
        }

        /** Spine-distributed look-at: the look yaw/pitch budget is split across a chain of bones
         *  (head, neck, chest…) by per-link share — see {@link LookAtAdditive.Link}. */
        @SafeVarargs
        public final @NotNull Builder<T, M> lookAtChain(float maxYaw, float maxPitch,
                                                        @NotNull LookAtAdditive.Link<M>... links) {
            return this.add(new LookAtAdditive<>(List.of(links), maxYaw, maxPitch));
        }

        /** Turn feedback (bank/sway from body yaw velocity) — see {@link TurnLeanAdditive}. */
        public @NotNull Builder<T, M> turnLean(@NotNull TurnLeanAdditive<T, M> lean) {
            return this.add(lean);
        }

        public @NotNull Rig<T, M> build() {
            return new Rig<>(List.copyOf(this.components));
        }
    }
}
