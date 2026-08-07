package net.darkblade.deluxelib.network.packet;

import net.darkblade.deluxelib.network.AbstractNetworkPacket;
import net.darkblade.deluxelib.network.ExtendedFriendlyByteBuf;
import net.darkblade.deluxelib.network.PacketSide;
import net.darkblade.deluxelib.network.ServerPacketContext;
import net.darkblade.deluxelib.network.Side;
import net.darkblade.deluxelib.test.ArpyEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.NotNull;

/**
 * Client → server: the possessing player's movement keys and look rotation for the arpy they pilot.
 *
 * <p>Sent every client tick while a possession is active. The body's own {@code Input} is frozen
 * client-side (so the standing body doesn't walk), so the arpy gets its movement intent from this
 * packet instead. The six keys are packed into one byte; only {@code forward} is actually read
 * server-side (the flight model is elytra-style — W thrusts along the aim, the mouse does all the
 * steering), the rest ride along for future use.
 *
 * <p>The look rotation travels <em>here</em> rather than being read off the server player, because
 * {@code ServerPlayer}'s rotation is not reliably synced while that client's camera entity is the
 * arpy — reading it makes the flight direction stop following the mouse.
 *
 * <p>The server accepts it only from the actual controller.
 */
@PacketSide(side = Side.SERVER)
public final class ArpyInputServerPacket extends AbstractNetworkPacket<ArpyInputServerPacket> {
    private static final int FORWARD = 1, BACKWARD = 2, LEFT = 4, RIGHT = 8, JUMP = 16, SHIFT = 32;

    private int arpyId;
    private byte keys;
    private float yaw;
    private float pitch;

    /** Required by {@code NetworkCreator.decodeFast}, which instantiates packets reflectively. */
    public ArpyInputServerPacket() {}

    public ArpyInputServerPacket(int arpyId, boolean forward, boolean backward, boolean left,
                                 boolean right, boolean jump, boolean shift, float yaw, float pitch) {
        this.arpyId = arpyId;
        int b = 0;
        if (forward) b |= FORWARD;
        if (backward) b |= BACKWARD;
        if (left) b |= LEFT;
        if (right) b |= RIGHT;
        if (jump) b |= JUMP;
        if (shift) b |= SHIFT;
        this.keys = (byte) b;
        this.yaw = yaw;
        this.pitch = pitch;
    }

    @Override
    protected void read(@NotNull ExtendedFriendlyByteBuf buf) {
        this.arpyId = buf.readVarInt();
        this.keys = buf.readByte();
        this.yaw = buf.readFloat();
        this.pitch = buf.readFloat();
    }

    @Override
    protected void write(@NotNull ExtendedFriendlyByteBuf buf) {
        buf.writeVarInt(this.arpyId);
        buf.writeByte(this.keys);
        buf.writeFloat(this.yaw);
        buf.writeFloat(this.pitch);
    }

    @Override
    protected void executeServer(@NotNull ServerPacketContext context) {
        ServerLevel level = context.level;
        if (level == null || context.player == null) {
            return;
        }
        Entity entity = level.getEntity(this.arpyId);
        if (entity instanceof ArpyEntity arpy && arpy.getControllerId() == context.player.getId()) {
            arpy.setControlState((this.keys & FORWARD) != 0, this.yaw, this.pitch);
        }
    }
}
