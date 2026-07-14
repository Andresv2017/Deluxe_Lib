package net.darkblade.deluxelib.spawn;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;

/**
 * Entity per-biome spawn registration API.
 * <br><br>
 * The registration process is deferred to {@link DeluxeBiomeSpawnBuilder}. Entries are written out
 * as {@code forge:add_spawns} biome modifiers by {@link DeluxeBiomeSpawnProvider} during datagen.
 */
public final class DeluxeBiomeSpawns {

    private static final List<DeluxeBiomeSpawnEntry<?>> ENTRIES = new ArrayList<>();

    private DeluxeBiomeSpawns() {
        ;;
    }

    /**
     * Creates a builder for a new spawn entry.
     *
     * @param entityType the entity in this context
     * @param category the category for spawning
     */
    public static <T extends Mob> DeluxeBiomeSpawnBuilder<T> builder(Supplier<EntityType<T>> entityType, MobCategory category) {
        return new DeluxeBiomeSpawnBuilder<>(entityType, category);
    }

    /**
     * Adds a finalized entry to the registry. Internal
     */
    static <T extends Mob> void addEntry(DeluxeBiomeSpawnEntry<T> entry) {
        ENTRIES.add(entry);
    }

    /**
     * Returns all registered spawn entries. Internal
     */
    public static List<DeluxeBiomeSpawnEntry<?>> getEntries() {
        return Collections.unmodifiableList(ENTRIES);
    }

}
