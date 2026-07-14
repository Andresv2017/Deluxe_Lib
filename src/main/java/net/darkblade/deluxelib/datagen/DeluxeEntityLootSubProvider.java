package net.darkblade.deluxelib.datagen;

import net.minecraft.data.loot.EntityLootSubProvider;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;

import java.util.HashSet;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Base entity loot table datagen provider for consumers of DeluxeLib.
 *
 * <p>Call {@link #add(EntityType, LootTable.Builder)} in {@link #addLootTables()} for any entity
 * that needs real drops. Every other entity in the register passed to the constructor gets an
 * empty loot table for free &mdash; enough for {@link net.darkblade.deluxelib.loot.DeluxeLoot}'s
 * tag-based drops to attach to (they need a loot table to exist at all, see its docs), and to
 * satisfy vanilla's loot table validation.</p>
 *
 * <p>Pair with {@link DeluxeEntityLootProvider} to wire this into {@code GatherDataEvent}.</p>
 *
 * <pre>{@code
 * public class MyEntityLoot extends DeluxeEntityLootSubProvider {
 *     public MyEntityLoot() {
 *         super(MyEntities.ENTITY_TYPES);
 *     }
 *
 *     @Override
 *     protected void addLootTables() {
 *         add(MyEntities.BOSS.get(), LootTable.lootTable().withPool(...));
 *         // everything else in MyEntities.ENTITY_TYPES falls back to an empty table
 *     }
 * }
 * }</pre>
 */
public abstract class DeluxeEntityLootSubProvider extends EntityLootSubProvider {

    private final DeferredRegister<EntityType<?>> register;
    private final Set<EntityType<?>> populated = new HashSet<>();

    protected DeluxeEntityLootSubProvider(DeferredRegister<EntityType<?>> register) {
        super(FeatureFlags.VANILLA_SET);
        this.register = register;
    }

    /**
     * Call {@link #add(EntityType, LootTable.Builder)} here for any entity with real drops.
     */
    protected abstract void addLootTables();

    @Override
    public final void generate() {
        addLootTables();

        for (final RegistryObject<EntityType<?>> entry : register.getEntries()) {
            final EntityType<?> type = entry.get();
            if (!populated.contains(type)) {
                add(type, LootTable.lootTable());
            }
        }
    }

    @Override
    protected void add(EntityType<?> type, LootTable.Builder table) {
        populated.add(type);
        super.add(type, table);
    }

    @Override
    protected Stream<EntityType<?>> getKnownEntityTypes() {
        return register.getEntries().stream().map(RegistryObject::get);
    }

}
