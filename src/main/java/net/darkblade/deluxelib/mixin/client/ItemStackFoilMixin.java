package net.darkblade.deluxelib.mixin.client;

import net.darkblade.deluxelib.client.render.GlintStyles;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Makes a stack with a registered {@link GlintStyles} entry glint at all.
 *
 * <p>Two separate things have to be true for a custom glint to appear, and this is the first:
 * something must answer yes to "does this shimmer". {@code ItemStack.hasFoil} asks
 * {@code Item.isFoil(stack)}, and the items this feature exists for — cooked beef, a baked potato —
 * are vanilla's, so there is no {@code Item} of ours to override. 26.1 has no such problem: it sets
 * {@code ENCHANTMENT_GLINT_OVERRIDE} on the stack, a data component that arrived in 1.20.5.
 *
 * <p>The second thing is <i>which</i> texture it shimmers with, and that is
 * {@code ItemRendererMixin}'s job.
 *
 * <p>Client-side only, and deliberately so: {@link GlintStyles} reaches {@code RenderType} through
 * {@link net.darkblade.deluxelib.client.render.GlintStyle}, which does not exist on a dedicated
 * server. {@code hasFoil} is called on both sides, so this mixin has to sit in the client list of
 * the config, not the common one.
 *
 * <p>The {@code isEmpty} guard is not decoration. This runs on every stack that is drawn, every
 * frame, and with no styles registered it has to cost one field read.
 */
@Mixin(ItemStack.class)
public abstract class ItemStackFoilMixin {

    @Inject(method = "hasFoil", at = @At("HEAD"), cancellable = true, require = 0)
    private void deluxelib$glintStyleForcesFoil(CallbackInfoReturnable<Boolean> cir) {
        if (GlintStyles.isEmpty()) {
            return;
        }
        if (GlintStyles.forStack((ItemStack) (Object) this) != null) {
            cir.setReturnValue(true);
        }
    }
}
