package net.darkblade.deluxelib.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.darkblade.deluxelib.client.PerchClient;
import net.darkblade.deluxelib.client.render.ShieldPoseNudges;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Two first-person hooks on {@link ItemInHandRenderer}.
 *
 * <ul>
 *   <li>{@code renderItem} — a small block-pose nudge. Registering a shield as {@code ShieldItem}
 *       skips vanilla's hardcoded "raise defensively" first-person transform (it only applies to
 *       non-{@code ShieldItem} blocking items), which is wanted, since that transform rotates a
 *       custom shield's grip into view. But it also makes blocking look identical to just holding
 *       the shield. This adds a nudge of our own so blocking still reads, without reintroducing the
 *       ugly vanilla fallback. Which items get it is not decided here: an item opts in through
 *       {@link ShieldPoseNudges}.</li>
 *   <li>{@code renderPlayerArm} — draws a perched companion on the local player's own hand. That
 *       view never goes through {@code RenderLivingEvent}, so {@link PerchClient} has a dedicated
 *       path for it.</li>
 * </ul>
 *
 * <p>Hooked at {@code renderItem} rather than the much larger {@code renderArmWithItem}: it is
 * called once per hand with the {@link PoseStack} already positioned, and any transform added here
 * unwinds automatically via the caller's own {@code popPose()} — nothing to push or pop on our end.
 *
 * <p>Three signature differences from the 26.1 branch, all from the render rework that has not
 * happened here: {@code renderItem} still takes an explicit {@code leftHand} flag and a
 * {@link MultiBufferSource} rather than a {@code SubmitNodeCollector}; the use animation enum is
 * {@link UseAnim}, not {@code ItemUseAnimation}; and {@code renderPlayerArm} carries no partial
 * tick, so it is read from {@link Minecraft#getFrameTime()}.
 *
 * <p>{@code require = 0} throughout, matching the other render mixins on this branch: mods that
 * heavily rewrite entity rendering can make these injection points unresolvable, and both effects
 * are cosmetic. Soft-failing loses the nudge; failing hard would lose the game.
 */
@Mixin(ItemInHandRenderer.class)
public abstract class ItemInHandRendererMixin {

    @Inject(method = "renderItem", at = @At("HEAD"), require = 0)
    private void deluxelib$blockPoseNudge(LivingEntity mob, ItemStack itemStack, ItemDisplayContext type,
                                          boolean leftHand, PoseStack poseStack, MultiBufferSource buffer,
                                          int combinedLight, CallbackInfo ci) {
        if (type != ItemDisplayContext.FIRST_PERSON_LEFT_HAND && type != ItemDisplayContext.FIRST_PERSON_RIGHT_HAND) {
            return;
        }
        if (!ShieldPoseNudges.isRegistered(itemStack) || !mob.isUsingItem() || mob.getUseItem() != itemStack
                || itemStack.getUseAnimation() != UseAnim.BLOCK) {
            return;
        }

        float invert = type == ItemDisplayContext.FIRST_PERSON_LEFT_HAND ? -1.0F : 1.0F;
        poseStack.translate(invert * 0.07F, -0.10F, 0.14F);
        poseStack.mulPose(Axis.XP.rotationDegrees(-14.0F));
        poseStack.mulPose(Axis.YP.rotationDegrees(invert * 9.0F));
    }

    @Inject(method = "renderPlayerArm(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;IFFLnet/minecraft/world/entity/HumanoidArm;)V",
            at = @At("TAIL"), require = 0)
    private void deluxelib$renderPerchedOnHand(PoseStack poseStack, MultiBufferSource buffer, int combinedLight,
                                               float equippedProgress, float swingProgress, HumanoidArm arm,
                                               CallbackInfo ci) {
        PerchClient.renderFirstPersonPerchedEntity(poseStack, buffer, combinedLight,
                Minecraft.getInstance().getFrameTime(), arm);
    }
}
