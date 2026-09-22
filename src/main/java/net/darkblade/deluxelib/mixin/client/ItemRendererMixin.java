package net.darkblade.deluxelib.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.logging.LogUtils;
import net.darkblade.deluxelib.client.render.GlintStyle;
import net.darkblade.deluxelib.client.render.GlintStyles;
import net.darkblade.deluxelib.client.render.HelmetInteriors;
import net.darkblade.deluxelib.client.render.ItemDisplayTuner;
import net.minecraft.client.model.geom.ModelPart;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import com.mojang.blaze3d.vertex.VertexMultiConsumer;
import net.minecraft.client.renderer.block.model.ItemTransform;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.client.ForgeHooksClient;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Two things {@link ItemRenderer#render} needs help with:
 *
 * <ul>
 *   <li>Live-overriding the item's {@code display} transform for {@link ItemDisplayTuner}
 *       ({@code /itempose}).</li>
 *   <li>Swapping in the solid interior model a helmet registers with {@link HelmetInteriors},
 *       <b>replacing</b> the normal shell — not drawing alongside it — and only while the item is
 *       actually held in a hand.</li>
 * </ul>
 *
 * <p><b>The interior replaces, it does not add.</b> 26.1's own comment on this exact hook says why:
 * "the shell is thin and looks hollow up close. GUI/ground/worn-on-head still use the normal
 * model, where the shell reads fine." {@code ItemStackRenderStateMixin.deluxelib$applyHelmetInterior}
 * does this by zeroing the render state's layer count and installing exactly one new layer — the
 * interior — gated on {@code ItemDisplayContext} being one of the four hand contexts.
 *
 * <p>1.20.1 has no render-state/layer list to swap — {@link ItemRenderer#render} draws its one
 * {@link BakedModel} inline — so the equivalent here is a cancellable {@code HEAD} injection: for a
 * hand context on an item with a registered interior, draw the interior directly and cancel the
 * rest of {@code render}, skipping the shell entirely. Every other context (GUI, ground, worn,
 * dispenser/{@code FIXED}) falls through untouched and renders the normal shell.
 *
 * <p>Because the swap cancels before the tuner's redirect further down {@code render} is reached,
 * it applies the tuner itself: with {@code /itempose} targeting a held helmet, the tuned transform
 * moves the interior, the same way 26.1's tuner runs after the swap on the same layer.
 *
 * <p>{@code require = 0} throughout, matching the other render mixins on this branch.
 */
@Mixin(ItemRenderer.class)
public abstract class ItemRendererMixin {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static boolean deluxelib$loggedSwap;
    private static boolean deluxelib$loggedMiss;

    private ItemStack deluxelib$renderingStack = ItemStack.EMPTY;

    @Inject(method = "render", at = @At("HEAD"), cancellable = true, require = 0)
    private void deluxelib$swapHelmetInterior(ItemStack itemStack, ItemDisplayContext displayContext,
                                              boolean leftHand, PoseStack poseStack, MultiBufferSource buffer,
                                              int combinedLight, int combinedOverlay, BakedModel model,
                                              CallbackInfo ci) {
        this.deluxelib$renderingStack = itemStack;
        if (itemStack.isEmpty() || !deluxelib$isHandContext(displayContext)) {
            return;
        }
        ModelPart interior = HelmetInteriors.modelFor(itemStack.getItem());
        if (interior == null) {
            if (!deluxelib$loggedMiss) {
                deluxelib$loggedMiss = true;
                LOGGER.info("[DLXITEM] no registered helmet interior for {} in a hand context "
                        + "(this logs once; if you expected {} to have one, HelmetInteriors.register "
                        + "for it never ran or resolved a different Item instance)",
                        itemStack.getItem(), itemStack.getItem());
            }
            return;
        }
        if (!deluxelib$loggedSwap) {
            deluxelib$loggedSwap = true;
            LOGGER.info("[DLXITEM] swapping to the registered helmet interior for {} ({})",
                    itemStack.getItem(), displayContext);
        }
        ResourceLocation texture = HelmetInteriors.textureFor(itemStack.getItem());
        poseStack.pushPose();
        // Exactly 26.1's pose, read off its ItemStackRenderState: the swap reuses layers[0] without
        // clearing it (newLayer() does not clear), so the interior keeps the helmet's own display
        // transform for this context — or the tuner's, which 26.1 applies after the swap to the same
        // layer. Then LayerRenderState.submit hands the pose to the special renderer as is: no
        // -0.5 recenter and no axis flip, those belong to the cuboid quad path only.
        ItemTransform transform;
        if (ItemDisplayTuner.shouldApply(displayContext, ItemDisplayTuner.matchesTarget(itemStack))) {
            ItemDisplayTuner.seedIfNeeded(displayContext, model.getTransforms().getTransform(displayContext));
            transform = ItemDisplayTuner.buildTransform(displayContext);
        } else {
            transform = model.getTransforms().getTransform(displayContext);
        }
        transform.apply(leftHand, poseStack);
        // 26.1's RenderTypes.entityCutout sits on a pipeline built withCull(false); 1.20.1's
        // entityCutout culls. The dark interior seen through the face opening is the shell's back
        // faces, so the 1.20.1 equivalent is entityCutoutNoCull — with entityCutout it reads hollow.
        VertexConsumer consumer = buffer.getBuffer(RenderType.entityCutoutNoCull(texture));
        interior.render(poseStack, consumer, combinedLight, combinedOverlay);
        poseStack.popPose();
        ci.cancel();
    }

    private static boolean deluxelib$isHandContext(ItemDisplayContext ctx) {
        return ctx == ItemDisplayContext.FIRST_PERSON_LEFT_HAND || ctx == ItemDisplayContext.FIRST_PERSON_RIGHT_HAND
            || ctx == ItemDisplayContext.THIRD_PERSON_LEFT_HAND || ctx == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND;
    }

    @Redirect(method = "render", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraftforge/client/ForgeHooksClient;handleCameraTransforms("
                    + "Lcom/mojang/blaze3d/vertex/PoseStack;"
                    + "Lnet/minecraft/client/resources/model/BakedModel;"
                    + "Lnet/minecraft/world/item/ItemDisplayContext;Z)"
                    + "Lnet/minecraft/client/resources/model/BakedModel;"))
    private BakedModel deluxelib$applyTunedTransform(PoseStack poseStack, BakedModel model,
                                                      ItemDisplayContext displayContext, boolean leftHand) {
        boolean tuned = ItemDisplayTuner.matchesTarget(this.deluxelib$renderingStack);
        if (ItemDisplayTuner.shouldApply(displayContext, tuned)) {
            ItemTransform base = model.getTransforms().getTransform(displayContext);
            ItemDisplayTuner.seedIfNeeded(displayContext, base);
            ItemDisplayTuner.buildTransform(displayContext).apply(leftHand, poseStack);
            return model;
        }
        return ForgeHooksClient.handleCameraTransforms(poseStack, model, displayContext, leftHand);
    }

    /**
     * Swaps the glint's render type for the one the stack's {@link GlintStyle} asks for.
     *
     * <p>Neither of vanilla's two foil helpers is handed the stack — they take a render type and two
     * booleans — so the style has to be looked up from the stack this mixin already captured at the
     * head of {@code render}. The two redirects mirror vanilla's own choice between the five glint
     * render types; {@code GlintStyle} holds that logic so both sides read the same.
     *
     * <p>With no style matching, both fall through to the original call and vanilla's glint is
     * untouched.
     */
    @Redirect(method = "render", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/ItemRenderer;getFoilBuffer("
                    + "Lnet/minecraft/client/renderer/MultiBufferSource;"
                    + "Lnet/minecraft/client/renderer/RenderType;ZZ)"
                    + "Lcom/mojang/blaze3d/vertex/VertexConsumer;"))
    private VertexConsumer deluxelib$styledFoilBuffer(MultiBufferSource buffer, RenderType renderType,
                                                      boolean isItem, boolean glint) {
        GlintStyle style = glint ? GlintStyles.forStack(this.deluxelib$renderingStack) : null;
        if (style == null) {
            return ItemRenderer.getFoilBuffer(buffer, renderType, isItem, glint);
        }
        return VertexMultiConsumer.create(
                buffer.getBuffer(style.forFoilBuffer(renderType, isItem)),
                buffer.getBuffer(renderType));
    }

    @Redirect(method = "render", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/ItemRenderer;getFoilBufferDirect("
                    + "Lnet/minecraft/client/renderer/MultiBufferSource;"
                    + "Lnet/minecraft/client/renderer/RenderType;ZZ)"
                    + "Lcom/mojang/blaze3d/vertex/VertexConsumer;"))
    private VertexConsumer deluxelib$styledFoilBufferDirect(MultiBufferSource buffer, RenderType renderType,
                                                            boolean noEntity, boolean glint) {
        GlintStyle style = glint ? GlintStyles.forStack(this.deluxelib$renderingStack) : null;
        if (style == null) {
            return ItemRenderer.getFoilBufferDirect(buffer, renderType, noEntity, glint);
        }
        return VertexMultiConsumer.create(
                buffer.getBuffer(style.forFoilBufferDirect(noEntity)),
                buffer.getBuffer(renderType));
    }
}
