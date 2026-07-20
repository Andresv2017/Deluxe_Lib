package net.darkblade.deluxelib.client.render;

import net.minecraft.client.model.HumanoidModel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.eventbus.api.Event;
import org.jetbrains.annotations.NotNull;

/**
 * Fired from {@link net.darkblade.deluxelib.mixin.client.HumanoidModelMixin} at the tail of every
 * {@code HumanoidModel#setupAnim} call, i.e. for every humanoid rider on every tick, mounted or
 * not. {@link RiderRenderEvents} is what actually filters this down to riders whose vehicle has
 * an {@link RiderPoseHandler}.
 */
@OnlyIn(Dist.CLIENT)
public class RiderPoseEvent<T extends LivingEntity> extends Event {
    public final T entity;
    public final HumanoidModel<T> model;

    public RiderPoseEvent(@NotNull T entity, @NotNull HumanoidModel<T> model) {
        this.entity = entity;
        this.model = model;
    }
}
