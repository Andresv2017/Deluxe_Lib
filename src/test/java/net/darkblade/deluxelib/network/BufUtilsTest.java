package net.darkblade.deluxelib.network;

import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BufUtilsTest {

    private static FriendlyByteBuf buf() {
        return new FriendlyByteBuf(Unpooled.buffer());
    }

    @Test
    void vec3SurvivesARoundTrip() {
        FriendlyByteBuf b = buf();
        BufUtils.writeVec3(b, new Vec3(1.5, -2.25, 3.75));
        Vec3 out = BufUtils.readVec3(b);
        assertEquals(1.5, out.x);
        assertEquals(-2.25, out.y);
        assertEquals(3.75, out.z);
    }

    @Test
    void blockPosSurvivesARoundTrip() {
        FriendlyByteBuf b = buf();
        BufUtils.writeBlockPos(b, new BlockPos(-40, 72, 1300));
        assertEquals(new BlockPos(-40, 72, 1300), BufUtils.readBlockPos(b));
    }

    @Test
    void theBufferIsFullyDrainedAfterReading() {
        FriendlyByteBuf b = buf();
        BufUtils.writeVec3(b, Vec3.ZERO);
        BufUtils.readVec3(b);
        assertEquals(0, b.readableBytes());
    }

    @Test
    void aListSurvivesARoundTripPreservingOrder() {
        FriendlyByteBuf b = buf();
        BufUtils.writeList(b, java.util.List.of("alpha", "beta", "gamma"), FriendlyByteBuf::writeUtf);
        assertEquals(java.util.List.of("alpha", "beta", "gamma"),
                BufUtils.readList(b, FriendlyByteBuf::readUtf));
    }
}
