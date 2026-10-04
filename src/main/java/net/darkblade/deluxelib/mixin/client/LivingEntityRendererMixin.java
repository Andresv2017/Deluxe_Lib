package net.darkblade.deluxelib.mixin.client;

import net.darkblade.deluxelib.anim.Animatable;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.NotNull;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Vanilla tints the whole model red/white for as long as {@code deathTime > 0}
 * ({@code LivingEntityRenderer.getOverlayCoords}, driven by {@code livingEntity.hurtTime > 0 ||
 * livingEntity.deathTime > 0}). That's unnoticeable during vanilla's brief ~1s flop, but it reads
 * as the corpse flashing red for the entire duration of a longer authored death animation instead
 * of playing it cleanly.
 *
 * <p>{@code getOverlayCoords} is {@code public static}, so it can't be reached by overriding a
 * hook in a {@code MobRenderer} subclass — it's called unqualified from inside
 * {@code LivingEntityRenderer.render()} itself, which resolves statically regardless of the
 * runtime type. Rather than redirecting that one call site inside {@code render()} (tried first;
 * Mixin rejected it — see git history), this injects straight into {@code getOverlayCoords}
 * itself and short-circuits the return value, one shared fix for every DeluxeLib mob.
 */
@OnlyIn(Dist.CLIENT)
@Mixin(LivingEntityRenderer.class)
public abstract class LivingEntityRendererMixin<T extends LivingEntity, M extends EntityModel<T>>
        extends EntityRenderer<T> implements RenderLayerParent<T, M> {

    protected LivingEntityRendererMixin(@NotNull EntityRendererProvider.Context context) {
        super(context);
    }

    // require = 0: this is a purely cosmetic fix (suppresses the vanilla red/white death-flash
    // tint during authored death animations). Observed to fail to resolve in some multi-mod
    // environments (target lookup via refmap comes back empty) despite working fine when
    // DeluxeLib is the only loaded mod. Root cause confirmed via HumanoidModelMixin/
    // RiderRotationsMixin crashing the same way in the wild: mods that heavily rewrite entity
    // model/rendering (e.g. Entity Model Features) can make injection points into these render
    // classes unresolvable while they're active. Soft-failing here means that, in whichever
    // environment this doesn't apply, mobs just get vanilla's default death flash back instead
    // of crashing the game.
    @Inject(method = "getOverlayCoords", at = @At("HEAD"), cancellable = true, require = 0)
    private static void deluxelib$stripDeathOverlay(LivingEntity entity, float whiteOverlayProgress,
                                                      CallbackInfoReturnable<Integer> cir) {
        // Only DeluxeLib mobs (authored death animations); vanilla and other mods keep their flash.
        if (entity instanceof Animatable<?> && entity.deathTime > 0) {
            cir.setReturnValue(OverlayTexture.NO_OVERLAY);
        }
    }
}
