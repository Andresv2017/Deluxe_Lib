package net.darkblade.deluxelib.test;

import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.NotNull;

@OnlyIn(Dist.CLIENT)
public class ArpyRenderer extends MobRenderer<ArpyEntity, ArpyModel> {
    private static final ResourceLocation TEXTURE = new ResourceLocation("deluxelib", "textures/entity/arpy.png");

    public ArpyRenderer(EntityRendererProvider.Context context) {
        super(context, new ArpyModel(context.bakeLayer(ArpyModel.LAYER_LOCATION)), 0.5F);
    }

    @Override
    public @NotNull ResourceLocation getTextureLocation(@NotNull ArpyEntity entity) {
        return TEXTURE;
    }
}
