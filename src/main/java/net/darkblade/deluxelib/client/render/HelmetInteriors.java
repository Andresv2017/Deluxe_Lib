package net.darkblade.deluxelib.client.render;

import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.EntityModelSet;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Registers a solid replacement model — a helmet's held-in-hand look — that swaps in for the
 * item's own thin shell model while it's actually held in a hand (first or third person, either
 * hand). Everywhere else the item renders (GUI, dropped, worn) keeps the normal shell, which reads
 * fine at that distance/scale; only up close does its hollowness show.
 *
 * <p>26.1's version of this class hands a {@code HelmetInteriorRenderer} to
 * {@code ItemStackRenderStateMixin}, which installs it as the render state's only layer — a
 * replacement, not an addition — gated on the display context being a hand context. 1.20.1 has no
 * render-state/layer list to swap, so this stays a plain {@code Item -> (ModelPart, texture)}
 * lookup, and {@code ItemRendererMixin} is what actually draws it: a cancellable injection at the
 * head of {@code ItemRenderer.render} that, for a hand context with a registered entry, draws the
 * replacement and skips the shell's own rendering entirely for that call.
 */
public final class HelmetInteriors {

    private record Entry(Supplier<? extends Item> item, ModelLayerLocation layer, ResourceLocation texture) {}

    private static final List<Entry> ENTRIES = new ArrayList<>();
    private static final Map<Item, ModelPart> MODELS = new IdentityHashMap<>();
    private static final Map<Item, ResourceLocation> TEXTURES = new IdentityHashMap<>();
    @Nullable
    private static EntityModelSet bakedFrom;

    /** Call from {@code FMLClientSetupEvent}. */
    public static synchronized void register(Supplier<? extends Item> item, ModelLayerLocation layer,
                                              ResourceLocation texture) {
        ENTRIES.add(new Entry(item, layer, texture));
    }

    @Nullable
    public static ModelPart modelFor(Item item) {
        ensureBaked();
        return MODELS.get(item);
    }

    @Nullable
    public static ResourceLocation textureFor(Item item) {
        ensureBaked();
        return TEXTURES.get(item);
    }

    /**
     * Rebakes on the first call and again whenever the client's {@link EntityModelSet} changes (a
     * resource reload), same trigger {@code HelmetInteriorRenderer} rebuilds on in 26.1.
     */
    private static void ensureBaked() {
        EntityModelSet modelSet = Minecraft.getInstance().getEntityModels();
        if (modelSet == bakedFrom) {
            return;
        }
        bakedFrom = modelSet;
        MODELS.clear();
        TEXTURES.clear();
        for (Entry entry : ENTRIES) {
            Item item = entry.item().get();
            MODELS.put(item, modelSet.bakeLayer(entry.layer()));
            TEXTURES.put(item, entry.texture());
        }
    }

    private HelmetInteriors() {}
}
