package net.darkblade.deluxelib.client.rig.component;

import net.darkblade.deluxelib.anim.IAnimateable;
import net.darkblade.deluxelib.client.anim.AnimBlend;
import net.darkblade.deluxelib.client.rig.AnimContext;
import net.darkblade.deluxelib.client.rig.RigComponent;
import net.minecraft.client.model.HierarchicalModel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.NotNull;


@OnlyIn(Dist.CLIENT)
public final class KeyframeBlend<T extends LivingEntity, M extends HierarchicalModel<T>>
        implements RigComponent<T, M> {

    private final long blendDurationMs;
    private final int  layer;

    public KeyframeBlend(long blendDurationMs, int layer) {
        this.blendDurationMs = blendDurationMs;
        this.layer           = layer;
    }

    @Override
    public void apply(@NotNull T entity, @NotNull M model, @NotNull AnimContext ctx) {
        if (!(entity instanceof IAnimateable<?> animable)) return;
        AnimBlend.applyBlended(model, animable.getAnimator(), ctx.ageInTicks(),
                this.blendDurationMs, this.layer);
    }
}
