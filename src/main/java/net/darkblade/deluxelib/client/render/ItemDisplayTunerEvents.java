package net.darkblade.deluxelib.client.render;

import net.darkblade.deluxelib.DeluxeLib;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.jetbrains.annotations.NotNull;

/**
 * Routes the numpad into {@link ItemDisplayTuner} via {@code InputEvent.Key}. The
 * {@code /deluxelib debug itempose ...} command tree that toggles/targets it lives in
 * {@code DeluxeCommands}. Mirrors the rider tuner's key plumbing in {@code RiderRenderEvents}.
 */
@Mod.EventBusSubscriber(modid = DeluxeLib.ID, value = Dist.CLIENT)
public final class ItemDisplayTunerEvents {

    @SubscribeEvent
    public static void onKeyInput(InputEvent.@NotNull Key event) {
        ItemDisplayTuner.onKey(event.getKey(), event.getAction());
    }

    private ItemDisplayTunerEvents() {}
}
