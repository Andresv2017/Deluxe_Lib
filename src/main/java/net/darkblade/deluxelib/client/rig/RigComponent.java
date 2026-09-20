package net.darkblade.deluxelib.client.rig;

import net.minecraft.client.model.HierarchicalModel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;


@OnlyIn(Dist.CLIENT)
@FunctionalInterface
public interface RigComponent<T extends LivingEntity, M extends HierarchicalModel<T>> {

    void apply(T entity, M model, AnimContext ctx);

    default void onBake(T entity, M model) {}
}
