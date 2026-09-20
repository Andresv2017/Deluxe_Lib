package net.darkblade.deluxelib.block;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.block.model.ItemTransform;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Draws a statue's item form — in the hand, in the inventory, on the ground, in a frame.
 *
 * <p>26.1 implements this as a {@code SpecialModelRenderer}, the hook its item pipeline offers for
 * an item whose appearance is real geometry rather than a baked quad model. 1.20.1 has no such
 * type; its equivalent is a {@link BlockEntityWithoutLevelRenderer}, which a mod attaches to an item
 * through {@code IClientItemExtensions.getCustomRenderer()}. Same role, different hook: vanilla
 * calls {@link #renderByItem} wherever it would otherwise have drawn the item's model.
 *
 * <p>Extending BEWLR means feeding its constructor the dispatcher and model set, which is why this
 * takes them from {@link Minecraft} — neither is used here (nothing is nested and the mesh is baked
 * by {@link StatueItems} beforehand), but the supertype requires them.
 */
@OnlyIn(Dist.CLIENT)
public class StatueItemRenderer extends BlockEntityWithoutLevelRenderer {

    private final StatueModel model;
    private final StatueConfig config;

    public StatueItemRenderer(StatueModel model, StatueConfig config) {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(),
                Minecraft.getInstance().getEntityModels());
        this.model = model;
        this.config = config;
    }

    @Override
    public void renderByItem(@NotNull ItemStack stack, @NotNull ItemDisplayContext context,
                             @NotNull PoseStack poseStack, @NotNull MultiBufferSource buffer,
                             int packedLight, int packedOverlay) {
        this.model.applyRestingPose(this.config.restingPose());
        this.model.renderToBuffer(poseStack, buffer.getBuffer(RenderType.entityCutoutNoCull(this.config.texture())),
                packedLight, packedOverlay, 1.0F, 1.0F, 1.0F, 1.0F);
    }

    /** The per-context display transform this statue wants, or {@code null} to use the default. */
    public @Nullable ItemTransform transformFor(ItemDisplayContext ctx) {
        return this.config.itemTransform(ctx);
    }
}
