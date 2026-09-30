package net.darkblade.deluxelib.config;

import com.electronwill.nightconfig.core.CommentedConfig;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class DeluxeServerConfigTest {

    /** Before a world is open (or in a test) the accessor answers with the default. */
    @Test
    void defaultsToOnePointPerDamageWhileUnloaded() {
        assertFalse(DeluxeServerConfig.SPEC.isLoaded());
        assertEquals(1.0, DeluxeServerConfig.mobPoisePerDamage());
    }

    @Test
    void followsTheLoadedValue() {
        DeluxeServerConfig.SPEC.acceptConfig(CommentedConfig.inMemory());
        try {
            DeluxeServerConfig.MOB_POISE_PER_DAMAGE.set(0.5);
            assertEquals(0.5, DeluxeServerConfig.mobPoisePerDamage());
        } finally {
            DeluxeServerConfig.SPEC.acceptConfig(null);
        }
    }

    @Test
    void theKeyLivesUnderPoise() {
        assertEquals(List.of("poise", "mob_poise_per_damage"), DeluxeServerConfig.MOB_POISE_PER_DAMAGE.getPath());
    }
}
