package net.darkblade.deluxelib.network.packet;

import net.darkblade.deluxelib.entity.possession.Possessable;
import net.darkblade.deluxelib.network.AbstractNetworkPacket;
import net.darkblade.deluxelib.network.ExtendedFriendlyByteBuf;
import net.darkblade.deluxelib.network.PacketSide;
import net.darkblade.deluxelib.network.ServerPacketContext;
import net.darkblade.deluxelib.network.Side;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.NotNull;

/**
 * Client → server: the player pressed the cancel-possession keybind. Ends the possession early
 * (before the 30 s timer). Accepted only from the actual controller (see
 * {@link Possessable#controlledBy}).
 */
@PacketSide(side = Side.SERVER)
public final class CancelPossessionServerPacket extends AbstractNetworkPacket<CancelPossessionServerPacket> {
    private int entityId;

    @Override
    protected void read(@NotNull ExtendedFriendlyByteBuf buf) {
        this.entityId = buf.readVarInt();
    }

    @Override
    protected void write(@NotNull ExtendedFriendlyByteBuf buf) {
        buf.writeVarInt(this.entityId);
    }

    @Override
    protected void executeServer(@NotNull ServerPacketContext context) {
        ServerLevel level = context.level;
        if (level == null || context.player == null) {
            return;
        }
        Possessable possessable = Possessable.controlledBy(level, context.player, this.entityId);
        if (possessable != null) {
            possessable.stopPossession();
        }
    }

    public CancelPossessionServerPacket(int entityId) {
        this.entityId = entityId;
    }

    public CancelPossessionServerPacket() {}
}
