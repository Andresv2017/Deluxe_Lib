package net.darkblade.deluxelib.datagen;

import net.minecraft.data.PackOutput;
import net.minecraft.data.loot.LootTableProvider;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;

import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Thin {@link LootTableProvider} wrapper that hides the {@code SubProviderEntry} /
 * {@code requiredTables} boilerplate for the common case of a single
 * {@link DeluxeEntityLootSubProvider}.
 *
 * <pre>{@code
 * public class MyLootTableProvider extends DeluxeEntityLootProvider {
 *     public MyLootTableProvider(PackOutput output) {
 *         super(output, MyEntityLoot::new);
 *     }
 * }
 * }</pre>
 */
public abstract class DeluxeEntityLootProvider extends LootTableProvider {

    protected DeluxeEntityLootProvider(PackOutput output, Supplier<? extends DeluxeEntityLootSubProvider> subProvider) {
        super(output, Set.of(), List.of(new SubProviderEntry(subProvider::get, LootContextParamSets.ENTITY)));
    }

}
