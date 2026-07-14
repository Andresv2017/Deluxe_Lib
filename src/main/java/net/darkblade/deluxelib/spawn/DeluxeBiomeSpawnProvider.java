package net.darkblade.deluxelib.spawn;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.minecraft.data.CachedOutput;
import net.minecraft.data.DataProvider;
import net.minecraft.data.PackOutput;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.biome.Biome;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Datagen provider that writes every {@link DeluxeBiomeSpawnEntry} registered via
 * {@link DeluxeBiomeSpawns} out as a vanilla-compatible {@code forge:add_spawns} biome modifier
 * &mdash; a plain datapack file, editable/removable by users and other mods like any other.
 *
 * <p>Only entries whose entity is registered under this provider's own {@code modId} are written,
 * so it's safe to call from each mod's datagen even though the registry is shared.</p>
 *
 * <pre>{@code
 * public class MyBiomeSpawnProvider extends DeluxeBiomeSpawnProvider {
 *     public MyBiomeSpawnProvider(PackOutput output) {
 *         super(output, MyMod.ID);
 *     }
 * }
 * }</pre>
 */
public class DeluxeBiomeSpawnProvider implements DataProvider {

    private static final String ADD_SPAWNS_TYPE = "forge:add_spawns";

    private final PackOutput.PathProvider pathProvider;
    private final String modId;

    public DeluxeBiomeSpawnProvider(PackOutput output, String modId) {
        this.pathProvider = output.createPathProvider(PackOutput.Target.DATA_PACK, "forge/biome_modifier");
        this.modId = modId;
    }

    @Override
    public CompletableFuture<?> run(CachedOutput cache) {
        final List<CompletableFuture<?>> futures = new ArrayList<>();

        for (final DeluxeBiomeSpawnEntry<?> entry : DeluxeBiomeSpawns.getEntries()) {
            final ResourceLocation entityId = ForgeRegistries.ENTITY_TYPES.getKey(entry.getEntityType());
            if (entityId == null || !entityId.getNamespace().equals(modId)) {
                continue;
            }

            final ResourceLocation fileId = new ResourceLocation(modId, entityId.getPath());
            futures.add(DataProvider.saveStable(cache, toJson(entry, entityId), pathProvider.json(fileId)));
        }

        return CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new));
    }

    private static JsonObject toJson(DeluxeBiomeSpawnEntry<?> entry, ResourceLocation entityId) {
        final JsonObject json = new JsonObject();
        json.addProperty("type", ADD_SPAWNS_TYPE);
        json.add("biomes", biomesToJson(entry));

        final JsonObject spawner = new JsonObject();
        spawner.addProperty("type", entityId.toString());
        spawner.addProperty("weight", entry.getWeight());
        spawner.addProperty("minCount", entry.getMinCount());
        spawner.addProperty("maxCount", entry.getMaxCount());

        final JsonArray spawners = new JsonArray();
        spawners.add(spawner);
        json.add("spawners", spawners);

        return json;
    }

    private static JsonElement biomesToJson(DeluxeBiomeSpawnEntry<?> entry) {
        if (entry.getBiomeTag() != null) {
            return new JsonPrimitive("#" + entry.getBiomeTag().location());
        }

        final List<ResourceKey<Biome>> ids = entry.getBiomeIds();
        if (ids.size() == 1) {
            return new JsonPrimitive(ids.get(0).location().toString());
        }

        final JsonArray array = new JsonArray();
        for (final ResourceKey<Biome> id : ids) {
            array.add(id.location().toString());
        }
        return array;
    }

    @Override
    public String getName() {
        return "Deluxe Biome Spawns: " + modId;
    }

}
