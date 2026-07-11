package net.darkblade.deluxelib.test;

import net.darkblade.deluxelib.client.render.CustomMobRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.NotNull;

@OnlyIn(Dist.CLIENT)
public class SpartanRenderer extends CustomMobRenderer<SpartanEntity, SpartanModel> {
    private static final ResourceLocation TEXTURE = new ResourceLocation("deluxelib", "textures/entity/spartan.png");

    public SpartanRenderer(EntityRendererProvider.Context ctx) {
        super(ctx, new SpartanModel(ctx.bakeLayer(SpartanModel.LAYER_LOCATION)), 0.5F);
    }

    @Override
    public @NotNull ResourceLocation getTextureLocation(@NotNull SpartanEntity entity) {
        return TEXTURE;
    }
}
