package net.darkblade.deluxelib;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Proves the test source set can use Minecraft types without booting the game.
 *
 * <p>If this class fails, none of the TDD tasks in the port plan are viable and the verification
 * strategy has to be rethought before anything is built on top of it. That is why it runs first.
 */
class HarnessSmokeTest {

    @Test
    void vec3IsUsableOutsideTheGame() {
        Vec3 v = new Vec3(1.0, 2.0, 3.0);
        assertEquals(3.0, v.z);
    }

    @Test
    void friendlyByteBufRoundTripsWithoutRegistries() {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeUtf("deluxelib");
        buf.writeFloat(0.5F);
        assertEquals("deluxelib", buf.readUtf());
        assertEquals(0.5F, buf.readFloat());
    }

    @Test
    void damageSourceTypeResolvesWithoutStaticInit() {
        // Only the type is resolved, never instantiated: that is exactly what Cortex's signatures do.
        assertNotNull(net.minecraft.world.damagesource.DamageSource.class.getName());
    }
}
