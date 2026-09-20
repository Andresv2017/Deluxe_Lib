package net.darkblade.deluxelib.network.packet;

import net.darkblade.deluxelib.entity.possession.Possessable;
import net.darkblade.deluxelib.network.AbstractNetworkPacket;
import net.darkblade.deluxelib.network.ExtendedFriendlyByteBuf;
import net.darkblade.deluxelib.network.PacketSide;
import net.darkblade.deluxelib.network.ServerPacketContext;
import net.darkblade.deluxelib.network.Side;
import net.minecraft.server.level.ServerLevel;
import net.darkblade.deluxelib.entity.possession.PossessionInput;
import org.jetbrains.annotations.NotNull;

/**
 * Client → server: the possessing player's WASD / space / shift <em>and</em> look rotation for the
 * {@link Possessable} they pilot.
 *
 * <p>Sent every tick while a possession is active. The body's own {@code ClientInput} is frozen
 * client-side (so the standing body doesn't walk), which also blanks {@code ServerPlayer#getLastClientInput};
 * the possessed entity therefore gets its movement intent from this packet instead. The controller's
 * yaw/pitch travel <b>in this same packet</b> and are handed to
 * {@link Possessable#setControlState(Input, float, float)}: while the camera sits on another entity
 * the server player's own rotation is not a usable substitute, so the look direction is sent
 * explicitly here rather than inferred from the vanilla player-rotation packets.
 *
 * <p>The six keys are packed into one byte. The server accepts it only from the actual controller
 * (see {@link Possessable#controlledBy}).
 */
@PacketSide(side = Side.SERVER)
public final class PossessedInputServerPacket extends AbstractNetworkPacket<PossessedInputServerPacket> {
    private static final int FORWARD = 1, BACKWARD = 2, LEFT = 4, RIGHT = 8, JUMP = 16, SHIFT = 32;

    private int entityId;
    private byte keys;
    private float yaw;
    private float pitch;

    @Override
    protected void read(@NotNull ExtendedFriendlyByteBuf buf) {
        this.entityId = buf.readVarInt();
        this.keys = buf.readByte();
        this.yaw = buf.readFloat();
        this.pitch = buf.readFloat();
    }

    @Override
    protected void write(@NotNull ExtendedFriendlyByteBuf buf) {
        buf.writeVarInt(this.entityId);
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
        Possessable possessable = Possessable.controlledBy(level, context.player, this.entityId);
        if (possessable != null) {
            possessable.setControlState(new PossessionInput(
                    (this.keys & FORWARD) != 0,
                    (this.keys & BACKWARD) != 0,
                    (this.keys & LEFT) != 0,
                    (this.keys & RIGHT) != 0,
                    (this.keys & JUMP) != 0,
                    (this.keys & SHIFT) != 0,
                    false), this.yaw, this.pitch);
        }
    }

    public PossessedInputServerPacket(int entityId, boolean forward, boolean backward, boolean left,
                                      boolean right, boolean jump, boolean shift, float yaw, float pitch) {
        this.entityId = entityId;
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

    public PossessedInputServerPacket() {}
}
