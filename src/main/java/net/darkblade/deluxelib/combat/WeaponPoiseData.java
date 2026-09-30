package net.darkblade.deluxelib.combat;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.mojang.logging.LogUtils;
import net.darkblade.deluxelib.DeluxeLib;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraftforge.event.AddReloadListenerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;

import java.util.HashMap;
import java.util.Map;

/**
 * Loads {@code data/<namespace>/deluxelib/weapon_poise/*.json} from every datapack into a
 * {@link WeaponPoiseTable}, again on each {@code /reload}. A file that is not valid JSON is skipped by
 * vanilla's loader, with its own error in the log.
 */
@Mod.EventBusSubscriber(modid = DeluxeLib.ID)
public final class WeaponPoiseData extends SimpleJsonResourceReloadListener {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** volatile: replaced on the reload thread, read on the server thread. */
    private static volatile WeaponPoiseTable table = WeaponPoiseTable.EMPTY;

    private WeaponPoiseData() {
        super(new Gson(), "deluxelib/weapon_poise");
    }

    public static WeaponPoiseTable table() {
        return table;
    }

    @Override
    protected void apply(@NotNull Map<ResourceLocation, JsonElement> files, @NotNull ResourceManager manager,
                         @NotNull ProfilerFiller profiler) {
        Map<String, JsonElement> byName = new HashMap<>();
        files.forEach((file, json) -> byName.put(file.toString(), json));
        table = WeaponPoiseTable.parse(byName,
                id -> ForgeRegistries.ITEMS.containsKey(new ResourceLocation(id)),
                message -> LOGGER.warn("[deluxelib] weapon_poise {}", message));
    }

    @SubscribeEvent
    public static void onAddReloadListeners(@NotNull AddReloadListenerEvent event) {
        event.addListener(new WeaponPoiseData());
    }
}
