package net.darkblade.deluxelib.mixin.client;

import net.darkblade.deluxelib.client.render.RiderPoseEvent;
import net.darkblade.deluxelib.client.render.RiderPoseHandler;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.common.MinecraftForge;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Posts {@link RiderPoseEvent} after every humanoid's {@code setupAnim} — including riders not
 * mounted on anything with a {@link RiderPoseHandler};
 * {@code RiderRenderEvents.ForgeEvents#onRiderPose} is what filters that down. Injecting at
 * {@code TAIL} means bone values a handler sets here overwrite vanilla's own walk/idle pose
 * instead of being overwritten by it.
 *
 * <p>Must NOT declare {@code extends HumanoidModel}: a mixin cannot extend its own target class.
 * Doing so gets the whole mixin rejected at prepare time with an InvalidMixinException
 * ("Super class ... was not found in the hierarchy of target class") — and since prepare-phase
 * rejection happens before injector counting, {@code require} never kicks in: the game boots
 * fine and the injection is just silently missing. Access to the model instance goes through
 * the {@code (HumanoidModel)(Object)this} double-cast instead.
 *
 * <p>{@code priority = 1100} (above the Mixin default of 1000) so this runs after any other mod's
 * plain {@code TAIL} injection into the same method, keeping the rider pose as the final word.
 *
 * <p>{@code require = 0}: mods that heavily rewrite entity model loading (e.g. Entity Model
 * Features) can make this injection point unresolvable in their presence — seen in the wild as a
 * hard crash ({@code InvalidInjectionException: ... could not find any targets matching
 * 'setupAnim(...)'}) that took down the whole game over what's ultimately a cosmetic feature.
 * Missing the injection now just means rider pose overrides silently don't apply for affected
 * players, instead of the game refusing to start.
 */
@OnlyIn(Dist.CLIENT)
@Mixin(value = HumanoidModel.class, priority = 1100)
public abstract class HumanoidModelMixin<T extends LivingEntity> {

    // remap defaults to true (do NOT set it false): at build time the annotation processor bakes a
    // refmap entry setupAnim -> its SRG name (m_6973_). In production Minecraft's methods ARE the SRG
    // names, so the injection resolves natively. In another project's dev environment the SRG refmap
    // is translated back to Mojang names by the Mixin service — but ONLY if that consuming project
    // enables it on its run configs: `mixin.env.remapRefMap=true` + `mixin.env.refMapRemappingFile`
    // pointing at its createSrgToMcp output (needed on BOTH client and server). With remap=false the
    // literal "setupAnim" matched in dev but silently no-op'd in production (SRG names), and require=0
    // hid that failure — which is exactly why the rider pose never applied outside dev.
    @SuppressWarnings("unchecked")
    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("TAIL"), require = 0)
    private void deluxelib$onSetupAnim(T entity, float limbSwing, float limbSwingAmount, float ageInTicks,
                                        float netHeadYaw, float headPitch, CallbackInfo ci) {
        MinecraftForge.EVENT_BUS.post(new RiderPoseEvent<>(entity, (HumanoidModel<T>) (Object) this));
    }
}
