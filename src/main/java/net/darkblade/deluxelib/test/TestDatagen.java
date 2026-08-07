package net.darkblade.deluxelib.test;

import net.darkblade.deluxelib.DeluxeLib;
import net.darkblade.deluxelib.datagen.DeluxeEntityLootProvider;
import net.darkblade.deluxelib.datagen.DeluxeEntityLootSubProvider;
import net.darkblade.deluxelib.datagen.DeluxeLangProvider;
import net.darkblade.deluxelib.spawn.DeluxeBiomeSpawnProvider;
import net.minecraft.data.DataGenerator;
import net.minecraft.data.PackOutput;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.loot.LootPool;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.entries.LootItem;
import net.minecraft.world.level.storage.loot.functions.SetItemCountFunction;
import net.minecraft.world.level.storage.loot.predicates.LootItemRandomChanceCondition;
import net.minecraft.world.level.storage.loot.providers.number.ConstantValue;
import net.minecraft.world.level.storage.loot.providers.number.UniformGenerator;
import net.minecraftforge.data.event.GatherDataEvent;

/**
 * Worked example of DeluxeLib's datagen helpers (lang auto-naming + biome spawns + per-entity loot
 * tables), wired to the example mobs in {@link TestRegistry}.
 * <br><br>
 * Not part of the library's public API.
 */
public final class TestDatagen {

    private TestDatagen() {
        ;;
    }

    public static void register(DataGenerator generator, PackOutput output, GatherDataEvent event) {
        generator.addProvider(event.includeClient(), new Lang(output));
        generator.addProvider(event.includeServer(), new BiomeSpawns(output));
        generator.addProvider(event.includeServer(), new EntityLoot(output));
    }

    private static final class Lang extends DeluxeLangProvider {
        Lang(PackOutput output) {
            super(output, DeluxeLib.ID, "en_us");
        }

        @Override
        protected void addTranslations() {
            // Manual override example: everything else falls back to auto-naming below.
            add(TestRegistry.ATHENIAN.get(), "Athenian Warrior");

            // Keybind name (shown in Options > Controls). Not an entity/item, so it's a raw key.
            add("key.deluxelib.athena_sight", "Athena's Sight");

            autoEntityNames(TestRegistry.ENTITY_TYPES);
        }
    }

    private static final class BiomeSpawns extends DeluxeBiomeSpawnProvider {
        BiomeSpawns(PackOutput output) {
            super(output, DeluxeLib.ID);
        }
    }

    private static final class EntityLoot extends DeluxeEntityLootProvider {
        EntityLoot(PackOutput output) {
            super(output, Loot::new);
        }
    }

    private static final class Loot extends DeluxeEntityLootSubProvider {
        Loot() {
            super(TestRegistry.ENTITY_TYPES);
        }

        @Override
        protected void addLootTables() {
            // Manual override example: Athenian drops 1-2 bones at 50% chance.
            add(TestRegistry.ATHENIAN.get(), LootTable.lootTable()
                .withPool(LootPool.lootPool()
                    .setRolls(ConstantValue.exactly(1))
                    .add(LootItem.lootTableItem(Items.BONE)
                        .apply(SetItemCountFunction.setCount(UniformGenerator.between(1, 2))))
                    .when(LootItemRandomChanceCondition.randomChance(0.5f))));

            // Spartan and Arpy fall back to an empty table automatically.
        }
    }

}
