package net.darkblade.deluxelib.block;

import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.EntityModelSet;
import net.minecraft.world.item.Item;
import org.jetbrains.annotations.Nullable;

import java.util.IdentityHashMap;
import java.util.Map;

public final class StatueItems {
    private static final Map<Item, StatueItemRenderer> RENDERERS = new IdentityHashMap<>();
    private static @Nullable EntityModelSet bakedFrom;
    private static int bakedEntryCount;

    @Nullable
    public static StatueItemRenderer forItem(Item item) {
        ensureBaked();
        return RENDERERS.get(item);
    }

    private static void ensureBaked() {
        EntityModelSet modelSet = Minecraft.getInstance().getEntityModels();
        if (modelSet == bakedFrom && bakedEntryCount == StatueRegistry.entries().size()) {
            return;
        }
        bakedFrom = modelSet;
        bakedEntryCount = StatueRegistry.entries().size();
        RENDERERS.clear();
        for (StatueRegistry.Entry entry : StatueRegistry.entries()) {
            StatueModel model = new StatueModel(modelSet.bakeLayer(entry.config().modelLayer()));
            RENDERERS.put(entry.blockItem().get(), new StatueItemRenderer(model, entry.config()));
        }
    }

    private StatueItems() {}
}
