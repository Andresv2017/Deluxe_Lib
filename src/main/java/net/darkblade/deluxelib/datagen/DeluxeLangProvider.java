package net.darkblade.deluxelib.datagen;

import net.minecraft.data.PackOutput;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraftforge.common.data.LanguageProvider;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;

import java.util.HashSet;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * Base lang datagen provider for consumers of DeluxeLib.
 *
 * <p>Call {@link #add(Item, String)} / {@link #add(Block, String)} / {@link #add(EntityType, String)}
 * as usual for anything that needs a specific display name, then finish with the matching
 * {@code autoXxxNames} call to derive the rest from their registry path
 * ({@code iron_sword -> "Iron Sword"}). Entries already named manually are skipped.</p>
 *
 * <pre>{@code
 * public class MyLangProvider extends DeluxeLangProvider {
 *     public MyLangProvider(PackOutput output) {
 *         super(output, MyMod.ID, "en_us");
 *     }
 *
 *     @Override
 *     protected void addTranslations() {
 *         add(MyItems.SPECIAL_SWORD.get(), "Sword of Destiny"); // manual override
 *         autoItemNames(MyItems.ITEMS);
 *         autoBlockNames(MyBlocks.BLOCKS);
 *         autoEntityNames(MyEntities.ENTITY_TYPES);
 *     }
 * }
 * }</pre>
 */
public abstract class DeluxeLangProvider extends LanguageProvider {

    private final Set<String> overridden = new HashSet<>();

    protected DeluxeLangProvider(PackOutput output, String modId, String locale) {
        super(output, modId, locale);
    }

    @Override
    public void add(Block key, String name) {
        overridden.add(key.getDescriptionId());
        super.add(key, name);
    }

    @Override
    public void add(Item key, String name) {
        overridden.add(key.getDescriptionId());
        super.add(key, name);
    }

    @Override
    public void add(EntityType<?> key, String name) {
        overridden.add(key.getDescriptionId());
        super.add(key, name);
    }

    /**
     * Auto-generates lang entries for every item in this register not already named via {@link #add(Item, String)}.
     */
    public void autoItemNames(DeferredRegister<Item> register) {
        autoNames(register, Item::getDescriptionId, this::add);
    }

    /**
     * Auto-generates lang entries for every block in this register not already named via {@link #add(Block, String)}.
     */
    public void autoBlockNames(DeferredRegister<Block> register) {
        autoNames(register, Block::getDescriptionId, this::add);
    }

    /**
     * Auto-generates lang entries for every entity type in this register not already named via
     * {@link #add(EntityType, String)}.
     */
    public void autoEntityNames(DeferredRegister<EntityType<?>> register) {
        autoNames(register, EntityType::getDescriptionId, this::add);
    }

    private <T> void autoNames(DeferredRegister<T> register, Function<T, String> descriptionId, BiConsumer<T, String> add) {
        for (RegistryObject<T> entry : register.getEntries()) {
            T value = entry.get();
            if (overridden.add(descriptionId.apply(value))) {
                add.accept(value, humanize(entry.getId().getPath()));
            }
        }
    }

    /**
     * {@code iron_sword -> "Iron Sword"}
     */
    private static String humanize(String path) {
        StringBuilder result = new StringBuilder(path.length());
        for (String word : path.split("_")) {
            if (word.isEmpty()) {
                continue;
            }
            if (result.length() > 0) {
                result.append(' ');
            }
            result.append(Character.toUpperCase(word.charAt(0)));
            if (word.length() > 1) {
                result.append(word, 1, word.length());
            }
        }
        return result.toString();
    }

}
