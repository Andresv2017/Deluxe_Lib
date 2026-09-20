package net.darkblade.deluxelib.block;

import net.minecraft.world.item.Item;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

public final class StatueRegistry {

    public record Entry(StatueType type, Supplier<? extends Item> blockItem, StatueConfig config) {}

    private static final List<Entry> ENTRIES = new ArrayList<>();
    private static final Map<StatueType, StatueConfig> BY_TYPE = new LinkedHashMap<>();

    public static synchronized void register(StatueType type, Supplier<? extends Item> blockItem, StatueConfig config) {
        if (BY_TYPE.putIfAbsent(type, config) != null) {
            throw new IllegalArgumentException("Statue already registered for type: " + type.id());
        }
        ENTRIES.add(new Entry(type, blockItem, config));
    }

    @Nullable
    public static StatueConfig configFor(StatueType type) {
        return BY_TYPE.get(type);
    }

    public static Collection<Entry> entries() {
        return Collections.unmodifiableList(ENTRIES);
    }

    public static Collection<StatueConfig> configs() {
        return Collections.unmodifiableCollection(BY_TYPE.values());
    }

    private StatueRegistry() {}
}
