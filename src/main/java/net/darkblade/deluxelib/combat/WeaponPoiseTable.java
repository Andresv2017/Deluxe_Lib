package net.darkblade.deluxelib.combat;

import com.google.gson.JsonElement;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * The weapon poise that datapacks give in {@code data/<namespace>/deluxelib/weapon_poise/*.json}:
 * <pre>{ "values": { "mymod:spear": 5.0, "#minecraft:axes": 7.0 } }</pre>
 * Keys are item ids or, after a {@code #}, item tags; a missing namespace means {@code minecraft}. Values are
 * poise per fully-charged hit, 0 or more.
 *
 * <p>Works on plain id strings and a tag predicate, never on the registries, so it can be tested without
 * the game running.
 */
public final class WeaponPoiseTable {

    public static final WeaponPoiseTable EMPTY = new WeaponPoiseTable(Map.of(), Map.of());

    private static final Pattern ID = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");

    private final Map<String, Float> items;
    private final Map<String, Float> tags;

    private WeaponPoiseTable(Map<String, Float> items, Map<String, Float> tags) {
        this.items = items;
        this.tags = tags;
    }

    /**
     * Reads {@code files} (file name → JSON) in alphabetical order of their names, so when two give the
     * same key the later one wins. Anything unusable is skipped with a message to {@code warn}; the rest
     * of the file, and every other file, still loads.
     */
    public static WeaponPoiseTable parse(Map<String, JsonElement> files, Predicate<String> itemExists,
                                         Consumer<String> warn) {
        Map<String, Float> items = new HashMap<>();
        Map<String, Float> tags = new HashMap<>();
        new TreeMap<>(files).forEach((file, json) -> {
            JsonElement values = json.isJsonObject() ? json.getAsJsonObject().get("values") : null;
            if (values == null || !values.isJsonObject()) {
                warn.accept(file + ": expected {\"values\": {...}}, file skipped");
                return;
            }
            for (Map.Entry<String, JsonElement> entry : values.getAsJsonObject().entrySet()) {
                String key = entry.getKey();
                boolean tag = key.startsWith("#");
                String id = normalize(tag ? key.substring(1) : key);
                if (id == null) {
                    warn.accept(file + ": \"" + key + "\" is not a valid id, skipped");
                    continue;
                }
                JsonElement value = entry.getValue();
                if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
                    warn.accept(file + ": \"" + key + "\" needs a number, skipped");
                    continue;
                }
                float poise = value.getAsFloat();
                if (!(poise >= 0.0F) || Float.isInfinite(poise)) {
                    warn.accept(file + ": \"" + key + "\" must be 0 or more, skipped");
                    continue;
                }
                if (!tag && !itemExists.test(id)) {
                    warn.accept(file + ": there is no item \"" + id + "\", skipped");
                    continue;
                }
                (tag ? tags : items).put(id, poise);
            }
        });
        return new WeaponPoiseTable(Map.copyOf(items), Map.copyOf(tags));
    }

    /**
     * Poise of the item {@code itemId}: its own entry, else the highest of the tags it is in
     * ({@code inTag}), else the value a mod registered in code ({@code registered}, may be null), else
     * {@code fallback}.
     */
    public float resolve(String itemId, Predicate<String> inTag, @Nullable Float registered, float fallback) {
        Float exact = this.items.get(itemId);
        if (exact != null) {
            return exact;
        }
        float best = -1.0F;
        for (Map.Entry<String, Float> entry : this.tags.entrySet()) {
            if (entry.getValue() > best && inTag.test(entry.getKey())) {
                best = entry.getValue();
            }
        }
        if (best >= 0.0F) {
            return best;
        }
        return registered != null ? registered : fallback;
    }

    private static @Nullable String normalize(String raw) {
        String id = raw.contains(":") ? raw : "minecraft:" + raw;
        return ID.matcher(id).matches() ? id : null;
    }
}
