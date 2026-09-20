package net.darkblade.deluxelib.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.logging.LogUtils;
import com.mojang.math.Axis;
import net.darkblade.deluxelib.DeluxeLib;
import net.darkblade.deluxelib.client.render.PerchPoseHandler;
import net.darkblade.deluxelib.client.render.RiderPoseEvent;
import net.darkblade.deluxelib.entity.perch.PerchPlacement;
import net.darkblade.deluxelib.entity.perch.Perchable;
import net.darkblade.deluxelib.mixin.client.LivingEntityRendererLayerAccessor;
import net.darkblade.deluxelib.network.packet.DismountPerchServerPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.HashMap;
import java.util.Map;

/**
 * Client half of the perch mechanic: poses the host's arm, draws the perched entity welded to it,
 * and suppresses the perched entity's own independent render so it isn't drawn twice.
 *
 * <p><b>How this differs from the 26.1 branch.</b> There, every lookup rides on the render state:
 * {@code RiderStateAccess} carries the perched entity's id on the host's
 * {@code LivingEntityRenderState}, and the nested draw goes through {@code submitRider}, which
 * deliberately skips {@code setupRotations}. D2 rejects that architecture, so here the host→perched
 * link is the {@link #PERCH_HOSTS} map rebuilt once per client tick, and the nested draw calls the
 * perched entity's renderer directly — the same idiom {@code RiderPassengerLayer} already uses on
 * this branch.
 */
@OnlyIn(Dist.CLIENT)
@Mod.EventBusSubscriber(modid = DeluxeLib.ID, value = Dist.CLIENT)
public final class PerchClient {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Host entity id → the thing perched on it. Rebuilt once per client tick. */
    private static final Map<Integer, Perchable> PERCH_HOSTS = new HashMap<>();

    public static int perchedEntityIdFor(int hostId) {
        Perchable perchable = PERCH_HOSTS.get(hostId);
        return perchable == null ? -1 : perchable.asEntity().getId();
    }

    public static boolean isPerchedEntity(Entity entity) {
        return entity instanceof Perchable perchable && perchable.isPerched();
    }

    public static void requestDismount() {
        DeluxeLib.NETWORK.sendToServer(new DismountPerchServerPacket());
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        PERCH_HOSTS.clear();
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        // One pass per tick over the render list, rather than a scan per entity per frame: the render
        // path asks these questions for every entity it draws, several times a frame.
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (entity instanceof Perchable perchable && perchable.isPerched()) {
                PERCH_HOSTS.put(perchable.getPerchTargetId(), perchable);
            }
        }
    }

    @SubscribeEvent
    public static void onRiderPose(RiderPoseEvent<?> event) {
        int perchedId = perchedEntityIdFor(event.entity.getId());
        if (perchedId == -1) {
            return;
        }
        // Not onto your own first-person hand.
        //
        // The raise below swings the right arm out to roughly horizontal, which is what a perch
        // needs in third person. First person draws that same arm through a different, hardcoded
        // transform chain in ItemInHandRenderer, already positioned in front of the camera — and
        // PlayerRenderer.renderHand calls setupAnim on the way, so this event fires there too.
        // Applying the raise on that path swings the hand clean out of the frustum: the arm simply
        // vanishes and the perched creature appears to float unsupported.
        //
        // The first-person view is covered instead by renderFirstPersonPerchedEntity, which places
        // the creature relative to the unposed hand.
        Minecraft mc = Minecraft.getInstance();
        if (event.entity == mc.player && mc.options.getCameraType().isFirstPerson()) {
            return;
        }
        // A perched entity whose renderer wants the whole host posed (both arms, a lean, drawn-up
        // legs) takes over completely — see PerchPoseHandler. Everything else keeps the falconry
        // single-arm raise below.
        if (dispatchHostPose(perchedId, event)) {
            return;
        }
        PerchPlacement placement = placementOf(perchedId);
        if (placement == null) {
            return;
        }
        // Safe to write raw bone values (rather than going through HumanoidPoseApplier): vanilla's
        // setupAnim recomputes arm rotation from scratch on every call, so the next humanoid drawn with
        // this shared model overwrites these — nothing to clean up. Sleeves need no handling either:
        // PlayerModel.setupAnim copies arm → sleeve AFTER super.setupAnim(), which is where this
        // TAIL-injected event fires from.
        event.model.rightArm.xRot = placement.armXRot();
        event.model.rightArm.yRot = placement.armYRot();
        event.model.rightArm.zRot = placement.armZRot();
    }

    /** Routes the host pose to the perched entity's renderer when it implements
     *  {@link PerchPoseHandler}. Returns whether it handled the pose. */
    private static <T extends LivingEntity> boolean dispatchHostPose(int perchedId,
                                                                     @NotNull RiderPoseEvent<T> event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !(mc.level.getEntity(perchedId) instanceof Perchable perchable)) {
            return false;
        }
        LivingEntity perched = perchable.asEntity();
        if (!(mc.getEntityRenderDispatcher().getRenderer(perched) instanceof PerchPoseHandler handler)) {
            return false;
        }
        handler.applyHostPose(perched, event.model, event.entity);
        return true;
    }

    /**
     * Suppresses a perched entity's own independent render — {@link #onRenderLivingPost} is the only
     * thing that draws it then, so without this it would appear twice (once trailing at its own
     * entity position, once welded to the arm).
     *
     * <p>This cancel used to need a re-entrancy guard, because the deliberate draw went back through
     * {@code EntityRenderer#render} and re-fired this very event, eating the render it was meant to
     * produce. {@link #renderPerchedModelOnly} draws the model itself now and never touches the
     * event, so the guard is gone.
     */
    @SubscribeEvent
    public static void onRenderLivingPre(RenderLivingEvent.Pre<?, ?> event) {
        if (isPerchedEntity(event.getEntity())) {
            event.setCanceled(true);
        }
    }

    /** Draws the perched entity into its host's render pass. */
    @SubscribeEvent
    public static void onRenderLivingPost(RenderLivingEvent.Post<?, ?> event) {
        LivingEntity host = event.getEntity();
        int perchedId = perchedEntityIdFor(host.getId());
        if (perchedId == -1) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !(mc.level.getEntity(perchedId) instanceof Perchable perchable)) {
            return;
        }
        LivingEntity perched = perchable.asEntity();
        if (!(mc.getEntityRenderDispatcher().getRenderer(perched) instanceof LivingEntityRenderer<?, ?>)) {
            return;
        }
        PerchPlacement placement = perchable.perchPlacement();
        float partialTick = event.getPartialTick();
        PoseStack poseStack = event.getPoseStack();

        poseStack.pushPose();
        // This event's pose stack is in ENTITY space: origin at the host's feet, +Y up, and the host's
        // body rotation NOT applied — Forge fires Post after LivingEntityRenderer#render has popped
        // its own transform. So the walk out to the hand happens in world axes here.
        float bodyRot = Mth.rotLerp(partialTick, host.yBodyRotO, host.yBodyRot);
        double yawRad = Math.toRadians(bodyRot);
        double sin = Math.sin(yawRad);
        double cos = Math.cos(yawRad);
        // Host's right is (-cos, -sin), forward is (-sin, cos): at yaw 0 they face +Z (south), so their
        // right hand points -X (west).
        poseStack.translate(
                -cos * placement.side() - sin * placement.forward(),
                placement.height(),
                -sin * placement.side() + cos * placement.forward());

        // Face the same way the host does — vanilla's own body-yaw convention from setupRotations.
        // This is 26.1's formula verbatim, and it is correct here for the same reason it is there:
        // nothing downstream rotates the model any more.
        //
        // It was not always. While this path went through EntityRenderer#render, that call applied
        // the PERCHED entity's own yaw via setupRotations, and a counter-rotation of
        // (hostYaw - perchedYaw) existed to cancel it back out. Drawing the model directly removed
        // the rotation being cancelled, so the compensation had to go with it. That counter-rotation
        // is the "unverified transform decision" phase 1 flagged; it turned out to be a symptom of
        // using the wrong draw call, not a facing choice worth keeping.
        poseStack.mulPose(Axis.YP.rotationDegrees(180.0F - bodyRot));

        // Into model space (Y down), which is what entity models are authored in. Third person
        // only — see renderPerchedModelOnly's javadoc for why first person must not do this.
        poseStack.scale(-1.0F, -1.0F, 1.0F);
        float scale = placement.modelScale();
        poseStack.scale(scale, scale, scale);

        renderPerchedModelOnly(perched, partialTick, poseStack, event.getMultiBufferSource(),
                event.getPackedLight());
        poseStack.popPose();
    }

    /**
     * Draws the perched entity welded onto the LOCAL player's own first-person hand — the counterpart
     * of {@link #onRenderLivingPost} for the one view that never goes through it. First person never
     * runs {@code RenderLivingEvent} for your own body — only your hand and held item render at all,
     * via {@code ItemInHandRenderer} — so that method's draw does not apply to what you see of
     * yourself.
     *
     * <p><b>It does still run {@code HumanoidModel#setupAnim}</b>, though, which this javadoc used to
     * deny: {@code PlayerRenderer.renderHand} calls it before drawing the arm. So
     * {@link #onRiderPose} fires on this path too and has to opt out of it explicitly, or the raise
     * meant for a third-person shoulder swings the first-person hand out of frame. This is the
     * dedicated first-person path,
     * called from {@code ItemInHandRendererMixin}'s {@code TAIL} injection into
     * {@code renderPlayerArm}, right after it draws the vanilla hand mesh.
     *
     * <p>Unlike {@link #onRenderLivingPost}, no world-space walk-out is needed: the incoming
     * {@code poseStack} never left model-local space to begin with, so this only needs a translate +
     * rotation/scale from the placement's {@code fp*} group.
     */
    public static void renderFirstPersonPerchedEntity(@NotNull PoseStack poseStack,
                                                      @NotNull MultiBufferSource buffer,
                                                      int packedLight,
                                                      float partialTick,
                                                      @NotNull HumanoidArm arm) {
        if (arm != HumanoidArm.RIGHT) {
            return;   // the falconry pose only ever raises the RIGHT arm
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null) {
            return;
        }
        int perchedId = perchedEntityIdFor(player.getId());
        if (perchedId == -1) {
            return;
        }
        if (!(mc.level.getEntity(perchedId) instanceof Perchable perchable)) {
            return;
        }
        if (!perchable.renderPerchedInFirstPerson()) {
            return;   // perched somewhere the first-person hand chain cannot represent
        }
        LivingEntity perched = perchable.asEntity();
        PerchPlacement placement = perchable.perchPlacement();

        poseStack.pushPose();
        poseStack.translate(placement.fpX(), placement.fpY(), placement.fpZ());
        poseStack.mulPose(Axis.XP.rotationDegrees(placement.fpXRot()));
        poseStack.mulPose(Axis.YP.rotationDegrees(placement.fpYRot()));
        poseStack.mulPose(Axis.ZP.rotationDegrees(placement.fpZRot()));
        float scale = placement.modelScale() * placement.fpScale();
        poseStack.scale(scale, scale, scale);
        renderPerchedModelOnly(perched, partialTick, poseStack, buffer, packedLight);
        poseStack.popPose();
    }

    /**
     * The nested draw itself, shared by both views.
     *
     * <p>The {@code scale(-1, -1, 1)} is not decoration. {@code EntityRenderer#render} applies that
     * same flip itself, once per call — the standard one every {@code LivingEntityRenderer} does. We
     * are invoking it a second time nested inside a pass that has already been flipped, so without
     * undoing the first flip here the two cancel and the entity draws net-unflipped: upside down and
     * mirrored. Same reasoning {@code RiderPassengerLayer} documents on this branch.
     */
    /**
     * Draws a perched entity — model then layers — without going through its renderer. The 1.20.1
     * stand-in for 26.1's {@code RiderPassengerLayer.submitRider}, and used by both views.
     *
     * <p><b>Why not just call the renderer.</b> {@code submitRider} hands the model straight to the
     * collector: no {@code setupRotations}, no shrink, no {@code translate(0, -1.501, 0)}.
     * {@code EntityRenderer#render} does all three, and every one of them is wrong here.
     * {@code setupRotations} turns the model by the entity's body yaw in <em>world</em> axes, and
     * the 1.501 step assumes the caller stands at the entity's feet — the caller is standing on a
     * hand. Third person tried the renderer first and looked plausible, lit and layered, while
     * sitting a metre above the arm. The numbers in {@link PerchPlacement} were tuned against
     * {@code submitRider}, so only this agrees with them.
     *
     * <p>Layers come from {@link LivingEntityRendererLayerAccessor}, drawn straight after the model
     * and in the same space, which is the order vanilla uses. Without them a perched creature loses
     * its armour, its held items and any emissive overlay — the copper owl's eyes would go out.
     *
     * <p><b>This does not flip into model space; the caller decides.</b> Not tidiness — it is the
     * one place the two views genuinely disagree, and 26.1 disagrees the same way. Third person
     * walks out to the hand in world axes and must flip; the first-person hand chain is already
     * oriented, and flipping there turns the creature upside down and mirrors it, far enough out of
     * frame to look exactly like nothing drew at all.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void renderPerchedModelOnly(@NotNull LivingEntity perched, float partialTick,
                                               @NotNull PoseStack poseStack, @NotNull MultiBufferSource buffer,
                                               int packedLight) {
        Minecraft mc = Minecraft.getInstance();
        if (!(mc.getEntityRenderDispatcher().getRenderer(perched) instanceof LivingEntityRenderer renderer)) {
            return;
        }
        EntityModel model = renderer.getModel();

        // The six values LivingEntityRenderer#render would have computed. A perched entity is not
        // walking, so the limb swing stays at rest; the head still tracks, which is the point.
        float bodyRot = Mth.rotLerp(partialTick, perched.yBodyRotO, perched.yBodyRot);
        float headRot = Mth.rotLerp(partialTick, perched.yHeadRotO, perched.yHeadRot);
        float netHeadYaw = headRot - bodyRot;
        float headPitch = Mth.lerp(partialTick, perched.xRotO, perched.getXRot());
        float ageInTicks = (float) perched.tickCount + partialTick;

        try {
            model.prepareMobModel(perched, 0.0F, 0.0F, partialTick);
            model.setupAnim(perched, 0.0F, 0.0F, ageInTicks, netHeadYaw, headPitch);
            RenderType renderType = model.renderType(renderer.getTextureLocation(perched));
            if (renderType == null) {
                return;
            }
            poseStack.pushPose();
            model.renderToBuffer(poseStack, buffer.getBuffer(renderType), packedLight,
                    OverlayTexture.NO_OVERLAY, 1.0F, 1.0F, 1.0F, 1.0F);

            // Layers live in the same model space, immediately after the model — the order vanilla
            // uses. Without them a perched creature loses its armour, its held items and any
            // emissive overlay; the copper owl's eyes would simply go out.
            for (Object raw : ((LivingEntityRendererLayerAccessor<?, ?>) renderer).deluxelib$layers()) {
                ((net.minecraft.client.renderer.entity.layers.RenderLayer) raw).render(
                        poseStack, buffer, packedLight, perched,
                        0.0F, 0.0F, partialTick, ageInTicks, netHeadYaw, headPitch);
            }
            poseStack.popPose();
        } catch (Throwable t) {
            LOGGER.error("Failed to render perched entity {} in first person", perched, t);
        }
    }

    /** The placement of the entity with this id, or {@code null} if it is gone or isn't perchable. */
    private static @Nullable PerchPlacement placementOf(int entityId) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return null;
        }
        return mc.level.getEntity(entityId) instanceof Perchable perchable ? perchable.perchPlacement() : null;
    }

    private PerchClient() {}
}
