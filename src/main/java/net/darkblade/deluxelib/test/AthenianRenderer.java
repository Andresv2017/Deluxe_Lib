package net.darkblade.deluxelib.test;

import net.darkblade.deluxelib.client.render.CustomMobRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.NotNull;

@OnlyIn(Dist.CLIENT)
public class AthenianRenderer extends CustomMobRenderer<AthenianEntity, AthenianModel> {
    private static final ResourceLocation TEXTURE = new ResourceLocation("deluxelib", "textures/entity/athenian.png");

    public AthenianRenderer(EntityRendererProvider.Context ctx) {
        super(ctx, new AthenianModel(ctx.bakeLayer(AthenianModel.LAYER_LOCATION)), 0.5F);
    }

    @Override
    public @NotNull ResourceLocation getTextureLocation(@NotNull AthenianEntity entity) {
        return TEXTURE;
    }
}
