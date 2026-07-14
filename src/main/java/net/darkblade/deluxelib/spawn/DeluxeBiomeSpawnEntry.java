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
 * Immutable descriptor for a mob biome spawn entry. Datagen'd into a vanilla-compatible
 * {@code forge:add_spawns} biome modifier by {@link DeluxeBiomeSpawnProvider}, so the result is a
 * regular datapack file: overridable/removable by users and other mods like any other.
 * <br><br>
 * Spawn placement rules (when/where within a biome an entity may spawn) are a separate concern
 * and should be registered with vanilla {@link net.minecraft.world.entity.SpawnPlacements#register}.
 */
public final class DeluxeBiomeSpawnEntry<T extends Mob> {

    private final Supplier<EntityType<T>> entityType;
    private final MobCategory category;

    private final int weight;
    private final int minCount;
    private final int maxCount;

    @Nullable
    private final TagKey<Biome> biomeTag;
    private final List<ResourceKey<Biome>> biomeIds;

    DeluxeBiomeSpawnEntry(
            Supplier<EntityType<T>> entityType,
            MobCategory category,
            int weight,
            int minCount,
            int maxCount,
            @Nullable TagKey<Biome> biomeTag,
            List<ResourceKey<Biome>> biomeIds
    ) {
        this.entityType = entityType;
        this.category = category;
        this.weight = weight;
        this.minCount = minCount;
        this.maxCount = maxCount;
        this.biomeTag = biomeTag;
        this.biomeIds = biomeIds;
    }

    public EntityType<T> getEntityType() {
        return entityType.get();
    }

    public Supplier<EntityType<T>> getEntityTypeSupplier() {
        return entityType;
    }

    public MobCategory getCategory() {
        return category;
    }

    public int getWeight() {
        return weight;
    }

    public int getMinCount() {
        return minCount;
    }

    public int getMaxCount() {
        return maxCount;
    }

    @Nullable
    public TagKey<Biome> getBiomeTag() {
        return biomeTag;
    }

    public List<ResourceKey<Biome>> getBiomeIds() {
        return biomeIds;
    }

}
