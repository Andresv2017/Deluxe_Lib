package net.darkblade.deluxelib.spawn;

import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.biome.Biome;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.Supplier;

/**
 * Builder for constructing {@link DeluxeBiomeSpawnEntry} instances.
 *
 * <pre>{@code
 * DeluxeBiomeSpawns.builder(() -> MyEntities.WOLF_KING.get(), MobCategory.MONSTER)
 *     .spawnRate(15, 1, 3)
 *     .biomeTag(BiomeTags.IS_FOREST)
 *     .submit();
 * }</pre>
 *
 * Entries built here are only registered in memory; call {@link DeluxeBiomeSpawnProvider} from
 * your own datagen entry point to actually write them out as {@code forge:add_spawns} biome
 * modifiers. Spawn placement rules are registered separately via vanilla
 * {@link net.minecraft.world.entity.SpawnPlacements#register}.
 */
public final class DeluxeBiomeSpawnBuilder<T extends Mob> {

    private final Supplier<EntityType<T>> entityType;
    private final MobCategory category;

    private int weight = 10;
    private int minCount = 1;
    private int maxCount = 1;

    @Nullable
    private TagKey<Biome> biomeTag;
    private List<ResourceKey<Biome>> biomeIds = List.of();

    DeluxeBiomeSpawnBuilder(Supplier<EntityType<T>> entityType, MobCategory category) {
        this.entityType = entityType;
        this.category = category;
    }

    /**
     * Sets the spawn weight and group size range
     */
    public DeluxeBiomeSpawnBuilder<T> spawnRate(int weight, int minCount, int maxCount) {
        this.weight = weight;
        this.minCount = minCount;
        this.maxCount = maxCount;
        return this;
    }

    /**
     * Restricts this spawn to every biome carrying the given tag, e.g. {@code BiomeTags.IS_FOREST}.
     */
    public DeluxeBiomeSpawnBuilder<T> biomeTag(TagKey<Biome> tag) {
        this.biomeTag = tag;
        this.biomeIds = List.of();
        return this;
    }

    /**
     * Restricts this spawn to the given specific biomes.
     */
    @SafeVarargs
    public final DeluxeBiomeSpawnBuilder<T> biomes(ResourceKey<Biome>... biomes) {
        this.biomeIds = List.of(biomes);
        this.biomeTag = null;
        return this;
    }

    /**
     * Finalizes and registers this spawn entry.
     * MUST be called during mod initialization.
     */
    public DeluxeBiomeSpawnEntry<T> submit() {
        if (biomeTag == null && biomeIds.isEmpty()) {
            throw new IllegalStateException(
                    "[DeluxeLib] DeluxeBiomeSpawnBuilder requires biomeTag(...) or biomes(...)"
            );
        }

        final DeluxeBiomeSpawnEntry<T> entry = new DeluxeBiomeSpawnEntry<>(
                entityType,
                category,
                weight,
                minCount,
                maxCount,
                biomeTag,
                biomeIds
        );

        DeluxeBiomeSpawns.addEntry(entry);

        return entry;
    }

}
