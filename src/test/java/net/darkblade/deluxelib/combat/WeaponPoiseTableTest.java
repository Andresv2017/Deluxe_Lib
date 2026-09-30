package net.darkblade.deluxelib.combat;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WeaponPoiseTableTest {

    private static final Set<String> ITEMS = Set.of("minecraft:stick", "minecraft:iron_axe", "mymod:spear");
    private static final Predicate<String> NO_TAGS = tag -> false;

    private final List<String> warnings = new ArrayList<>();

    /** Pairs of file name and JSON text, in the order given (the table must sort them itself). */
    private WeaponPoiseTable parse(String... fileAndJson) {
        Map<String, JsonElement> files = new LinkedHashMap<>();
        for (int i = 0; i < fileAndJson.length; i += 2) {
            files.put(fileAndJson[i], JsonParser.parseString(fileAndJson[i + 1]));
        }
        return WeaponPoiseTable.parse(files, ITEMS::contains, this.warnings::add);
    }

    @Test
    void readsItemsWithAndWithoutANamespace() {
        WeaponPoiseTable table = parse("a:one", "{\"values\": {\"stick\": 6, \"mymod:spear\": 5}}");
        assertEquals(6.0F, table.resolve("minecraft:stick", NO_TAGS, null, 2.0F));
        assertEquals(5.0F, table.resolve("mymod:spear", NO_TAGS, null, 2.0F));
        assertTrue(this.warnings.isEmpty(), this.warnings.toString());
    }

    @Test
    void aTagCoversItsItems() {
        WeaponPoiseTable table = parse("a:one", "{\"values\": {\"#minecraft:axes\": 7}}");
        assertEquals(7.0F, table.resolve("minecraft:iron_axe", "minecraft:axes"::equals, null, 2.0F));
        assertEquals(2.0F, table.resolve("minecraft:stick", NO_TAGS, null, 2.0F));
    }

    @Test
    void anExactEntryBeatsATag() {
        WeaponPoiseTable table = parse("a:one", "{\"values\": {\"#minecraft:axes\": 7, \"minecraft:iron_axe\": 9}}");
        assertEquals(9.0F, table.resolve("minecraft:iron_axe", "minecraft:axes"::equals, null, 2.0F));
    }

    @Test
    void theHighestMatchingTagWins() {
        WeaponPoiseTable table = parse("a:one", "{\"values\": {\"#a:light\": 3, \"#a:heavy\": 8}}");
        assertEquals(8.0F, table.resolve("minecraft:iron_axe", tag -> true, null, 2.0F));
    }

    @Test
    void theJsonBeatsTheApiAndTheApiBeatsTheClassRule() {
        WeaponPoiseTable table = parse("a:one", "{\"values\": {\"stick\": 6}}");
        assertEquals(6.0F, table.resolve("minecraft:stick", NO_TAGS, 4.0F, 2.0F));
        assertEquals(4.0F, table.resolve("minecraft:iron_axe", NO_TAGS, 4.0F, 7.0F));
        assertEquals(7.0F, table.resolve("minecraft:iron_axe", NO_TAGS, null, 7.0F));
    }

    @Test
    void theFileLaterInAlphabeticalOrderWins() {
        WeaponPoiseTable table = parse(
                "a:second", "{\"values\": {\"stick\": 9}}",
                "a:first", "{\"values\": {\"stick\": 1}}");
        assertEquals(9.0F, table.resolve("minecraft:stick", NO_TAGS, null, 2.0F));
    }

    @Test
    void badEntriesAreSkippedWithAWarningAndTheRestLoads() {
        WeaponPoiseTable table = parse("a:one", "{\"values\": {"
                + "\"Bad Id!\": 3, "
                + "\"minecraft:stick\": \"heavy\", "
                + "\"mymod:spear\": -1, "
                + "\"minecraft:not_an_item\": 4, "
                + "\"minecraft:iron_axe\": 7}}");
        assertEquals(7.0F, table.resolve("minecraft:iron_axe", NO_TAGS, null, 2.0F));
        assertEquals(2.0F, table.resolve("minecraft:stick", NO_TAGS, null, 2.0F));
        assertEquals(2.0F, table.resolve("mymod:spear", NO_TAGS, null, 2.0F));
        assertEquals(4, this.warnings.size(), this.warnings.toString());
    }

    @Test
    void aFileWithoutValuesIsSkippedAndTheOthersStillLoad() {
        WeaponPoiseTable table = parse(
                "a:broken", "[1, 2]",
                "a:good", "{\"values\": {\"stick\": 6}}");
        assertEquals(6.0F, table.resolve("minecraft:stick", NO_TAGS, null, 2.0F));
        assertEquals(1, this.warnings.size(), this.warnings.toString());
    }

    @Test
    void theEmptyTableFallsThrough() {
        assertEquals(3.0F, WeaponPoiseTable.EMPTY.resolve("minecraft:stick", NO_TAGS, 3.0F, 2.0F));
        assertEquals(2.0F, WeaponPoiseTable.EMPTY.resolve("minecraft:stick", NO_TAGS, null, 2.0F));
    }
}
