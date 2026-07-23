package net.darkblade.deluxelib.client.camera;

import net.darkblade.deluxelib.DeluxeLib;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.jetbrains.annotations.NotNull;

/**
 * Wires {@link CameraShaker} into the render loop. The offset is applied in
 * {@link ViewportEvent.ComputeCameraAngles}, which fires each frame right after the camera is set up, so the
 * shake nudges the already-positioned camera without fighting vanilla movement.
 */
@OnlyIn(Dist.CLIENT)
@Mod.EventBusSubscriber(modid = DeluxeLib.ID, value = Dist.CLIENT)
public final class CameraShakeHooks {

    private CameraShakeHooks() {
    }

    @SubscribeEvent
    public static void onComputeCameraAngles(ViewportEvent.@NotNull ComputeCameraAngles event) {
        Player player = Minecraft.getInstance().player;
        if (player != null) {
            CameraShaker.applyIfPresent(player, event.getCamera(), (float) event.getPartialTick());
        }
    }

    /** Drop any pending shakes when the client world goes away (disconnect, dimension reload, etc.). */
    @SubscribeEvent
    public static void onLevelUnload(LevelEvent.@NotNull Unload event) {
        if (event.getLevel().isClientSide()) {
            CameraShaker.clear();
        }
    }

}
