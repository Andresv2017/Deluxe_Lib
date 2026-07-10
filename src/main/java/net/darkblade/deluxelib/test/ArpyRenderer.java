package net.darkblade.deluxelib.test;

import net.darkblade.deluxelib.client.render.FlyingMobRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;

public class ArpyRenderer extends FlyingMobRenderer<ArpyEntity, ArpyModel> {

    private static final ResourceLocation TEXTURE_NORMAL = new ResourceLocation("deluxelib", "textures/entity/arpy.png");
    private static final ResourceLocation TEXTURE_ARMORED = new ResourceLocation("deluxelib", "textures/entity/arpy_armored.png");

    public ArpyRenderer(EntityRendererProvider.Context context) {
        super(context, new ArpyModel(context.bakeLayer(ArpyModel.LAYER_LOCATION)), 0.5f);
    }

    @Override
    public ResourceLocation getTextureLocation(ArpyEntity entity) {
        return entity.isArmored() ? TEXTURE_ARMORED : TEXTURE_NORMAL;
    }
}