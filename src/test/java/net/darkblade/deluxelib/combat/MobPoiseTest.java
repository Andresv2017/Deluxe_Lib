package net.darkblade.deluxelib.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MobPoiseTest {

    @Test
    void drainsTheDamageTimesTheFactor() {
        assertEquals(13.0F, MobPoise.fromDamage(13.0F, 1.0));
        assertEquals(4.0F, MobPoise.fromDamage(8.0F, 0.5));
    }

    @Test
    void aZeroFactorNeverDrains() {
        assertEquals(0.0F, MobPoise.fromDamage(13.0F, 0.0));
    }

    @Test
    void nonsenseDamageDrainsNothing() {
        assertEquals(0.0F, MobPoise.fromDamage(-5.0F, 1.0));
        assertEquals(0.0F, MobPoise.fromDamage(Float.NaN, 1.0));
        assertEquals(0.0F, MobPoise.fromDamage(Float.POSITIVE_INFINITY, 1.0));
    }
}
