package net.darkblade.deluxelib.mixin.client;

import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;

/**
 * Reaches {@code LivingEntityRenderer.layers}, which is {@code protected} with no getter.
 *
 * <p>Needed by {@link net.darkblade.deluxelib.client.PerchClient}, which draws a perched entity's
 * model itself rather than through {@code EntityRenderer#render} — see the reasoning there. Drawing
 * the model alone would silently drop every layer: armour, held items, and any emissive overlay a
 * consumer added. A perched creature with glowing eyes would keep its eyes shut.
 *
 * <p>26.1 has no equivalent problem; its {@code submitRider} calls {@code submitLayers} beside it,
 * because on that branch the layer list is reachable.
 */
@OnlyIn(Dist.CLIENT)
@Mixin(LivingEntityRenderer.class)
public interface LivingEntityRendererLayerAccessor<T extends LivingEntity, M extends EntityModel<T>> {

    @Accessor("layers")
    List<RenderLayer<T, M>> deluxelib$layers();
}
