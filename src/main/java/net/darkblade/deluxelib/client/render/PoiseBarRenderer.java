package net.darkblade.deluxelib.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.darkblade.deluxelib.DeluxeLib;
import net.darkblade.deluxelib.combat.PoiseEvents;
import net.darkblade.deluxelib.entity.GuardingMeleeEntity;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.jetbrains.annotations.NotNull;
import org.joml.Matrix4f;

/**
 * Draws the {@code /deluxelib debug poise} bar: a billboarded, textured poise bar over every
 * {@link GuardingMeleeEntity}'s head, filled to its synced poise fraction. Uses the {@code bar} /
 * {@code container} textures under {@code textures/gui}. Toggled via {@link PoiseEvents#isDebugBars()}
 * (a shared static — works in the singleplayer dev world debug is used in).
 */
@OnlyIn(Dist.CLIENT)
@Mod.EventBusSubscriber(modid = DeluxeLib.ID, value = Dist.CLIENT)
public final class PoiseBarRenderer {

    private static final ResourceLocation CONTAINER = new ResourceLocation(DeluxeLib.ID, "textures/gui/container.png");
    private static final ResourceLocation BAR = new ResourceLocation(DeluxeLib.ID, "textures/gui/bar.png");

    private static final float SCALE = 0.025F;                    // matches vanilla nametag scale
    private static final float WIDTH = 40.0F;                     // ~1 block wide at SCALE
    private static final float HEIGHT = WIDTH * 12.0F / 100.0F;   // keep the 100x12 texture aspect
    private static final float INSET = 0.8F;                      // fill sits inside the frame border
    private static final double MAX_RENDER_DIST_SQR = 32.0 * 32.0;

    private PoiseBarRenderer() {}

    @SubscribeEvent
    public static void onRenderLivingPost(RenderLivingEvent.@NotNull Post<?, ?> event) {
        if (!PoiseEvents.isDebugBars() || !(event.getEntity() instanceof GuardingMeleeEntity mob) || !mob.isAlive()) {
            return;
        }
        Camera camera = Minecraft.getInstance().gameRenderer.getMainCamera();
        if (camera.getPosition().distanceToSqr(mob.getX(), mob.getY(), mob.getZ()) > MAX_RENDER_DIST_SQR) {
            return;
        }
        float frac = Mth.clamp(mob.getPoiseFractionClient(event.getPartialTick()), 0.0F, 1.0F);

        PoseStack poseStack = event.getPoseStack();
        MultiBufferSource buffers = event.getMultiBufferSource();
        poseStack.pushPose();
        poseStack.translate(0.0, mob.getBbHeight() + 0.55, 0.0);
        poseStack.mulPose(camera.rotation());
        poseStack.scale(-SCALE, -SCALE, SCALE);
        Matrix4f matrix = poseStack.last().pose();

        float left = -WIDTH / 2.0F;
        // Fill first, inset inside the frame so the border always shows regardless of draw order.
        if (frac > 0.0F) {
            float fx0 = left + INSET;
            float fx1 = fx0 + (WIDTH - 2.0F * INSET) * frac;
            drawQuad(buffers.getBuffer(RenderType.textSeeThrough(BAR)), matrix,
                    fx0, INSET, fx1, HEIGHT - INSET, 0.0F, 0.0F, frac, 1.0F);
        }
        // Frame on top, full size.
        drawQuad(buffers.getBuffer(RenderType.textSeeThrough(CONTAINER)), matrix,
                left, 0.0F, left + WIDTH, HEIGHT, 0.0F, 0.0F, 1.0F, 1.0F);

        poseStack.popPose();
    }

    /** One textured quad in the POSITION_COLOR_TEX_LIGHTMAP format (text render type), full-bright,
     * wound like vanilla's nametag background so it faces the camera after the billboard transform. */
    private static void drawQuad(@NotNull VertexConsumer vc, @NotNull Matrix4f matrix,
                                 float x0, float y0, float x1, float y1,
                                 float u0, float v0, float u1, float v1) {
        int light = LightTexture.FULL_BRIGHT;
        vc.vertex(matrix, x0, y1, 0.0F).color(255, 255, 255, 255).uv(u0, v1).uv2(light).endVertex();
        vc.vertex(matrix, x1, y1, 0.0F).color(255, 255, 255, 255).uv(u1, v1).uv2(light).endVertex();
        vc.vertex(matrix, x1, y0, 0.0F).color(255, 255, 255, 255).uv(u1, v0).uv2(light).endVertex();
        vc.vertex(matrix, x0, y0, 0.0F).color(255, 255, 255, 255).uv(u0, v0).uv2(light).endVertex();
    }
}
