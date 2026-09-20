package net.darkblade.deluxelib.block;

import net.minecraft.client.animation.AnimationDefinition;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.renderer.block.model.ItemTransform;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;

import java.util.EnumMap;
import java.util.Map;

public final class StatueConfig {
    private final String name;
    private final ModelLayerLocation modelLayer;
    private final ResourceLocation texture;
    private final AnimationDefinition restingPose;
    private final Map<ItemDisplayContext, ItemTransform> itemTransforms;

    private final float x;
    private final float y;
    private final float z;
    private final float scale;

    public StatueConfig(String name, ModelLayerLocation modelLayer, ResourceLocation texture,
                         AnimationDefinition restingPose, float x, float y, float z, float scale,
                         Map<ItemDisplayContext, ItemTransform> itemTransforms) {
        this.name = name;
        this.modelLayer = modelLayer;
        this.texture = texture;
        this.restingPose = restingPose;
        this.x = x;
        this.y = y;
        this.z = z;
        this.scale = scale;
        this.itemTransforms = new EnumMap<>(itemTransforms);
    }

    public String name() {
        return name;
    }

    public ModelLayerLocation modelLayer() {
        return modelLayer;
    }

    public ResourceLocation texture() {
        return texture;
    }

    public AnimationDefinition restingPose() {
        return restingPose;
    }

    public float x() {
        return x;
    }

    public float y() {
        return y;
    }

    public float z() {
        return z;
    }

    public float scale() {
        return scale;
    }

    public ItemTransform itemTransform(ItemDisplayContext ctx) {
        return itemTransforms.get(ctx);
    }
}
