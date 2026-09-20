package net.darkblade.deluxelib.entity.ai.cortex;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BlackboardTest {

    private static final BlackboardKey<Integer> HITS = BlackboardKey.ofInt("hits");
    private static final BlackboardKey<Vec3> ANCHOR = BlackboardKey.ofVec3("anchor");
    private static final BlackboardKey<String> TAG = BlackboardKey.of("tag", "none");

    @Test
    void anUnsetKeyReturnsItsDefault() {
        Blackboard bb = new Blackboard();
        assertEquals(0, bb.get(HITS));
        assertEquals("none", bb.get(TAG));
        assertEquals(Vec3.ZERO, bb.get(ANCHOR));
    }

    @Test
    void putThenGetReturnsTheStoredValue() {
        Blackboard bb = new Blackboard();
        bb.put(HITS, 3);
        bb.put(TAG, "charging");
        assertEquals(3, bb.get(HITS));
        assertEquals("charging", bb.get(TAG));
    }

    @Test
    void bumpAddsToTheCurrentValueStartingFromTheDefault() {
        Blackboard bb = new Blackboard();
        bb.bump(HITS, 2);
        bb.bump(HITS, 3);
        assertEquals(5, bb.get(HITS));
    }

    @Test
    void dropRestoresTheDefaultForThatKeyOnly() {
        Blackboard bb = new Blackboard();
        bb.put(HITS, 7);
        bb.put(TAG, "x");
        bb.drop(HITS);
        assertEquals(0, bb.get(HITS));
        assertEquals("x", bb.get(TAG));
    }

    @Test
    void wipeRestoresEveryDefault() {
        Blackboard bb = new Blackboard();
        bb.put(HITS, 7);
        bb.put(TAG, "x");
        bb.wipe();
        assertEquals(0, bb.get(HITS));
        assertEquals("none", bb.get(TAG));
    }
}
