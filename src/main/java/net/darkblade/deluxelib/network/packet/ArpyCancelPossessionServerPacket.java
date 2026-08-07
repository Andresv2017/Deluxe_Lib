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
 * Client → server: the pilot pressed the toggle key to end the session.
 *
 * <p>There is no session timer, so this is the only <em>voluntary</em> way out. The involuntary
 * exits still cover every stuck case: the controller dying, logging out or changing dimension
 * (checked each tick by {@code PossessionGoal}), and the arpy dying or being removed. A dropped
 * packet just means pressing the key again.
 */
@PacketSide(side = Side.SERVER)
public final class ArpyCancelPossessionServerPacket extends AbstractNetworkPacket<ArpyCancelPossessionServerPacket> {

    private int arpyId;

    /** Required by {@code NetworkCreator.decodeFast}, which instantiates packets reflectively. */
    public ArpyCancelPossessionServerPacket() {}

    public ArpyCancelPossessionServerPacket(int arpyId) {
        this.arpyId = arpyId;
    }

    @Override
    protected void read(@NotNull ExtendedFriendlyByteBuf buf) {
        this.arpyId = buf.readVarInt();
    }

    @Override
    protected void write(@NotNull ExtendedFriendlyByteBuf buf) {
        buf.writeVarInt(this.arpyId);
    }

    @Override
    protected void executeServer(@NotNull ServerPacketContext context) {
        ServerLevel level = context.level;
        if (level == null || context.player == null) {
            return;
        }
        Entity entity = level.getEntity(this.arpyId);
        if (entity instanceof ArpyEntity arpy && arpy.getControllerId() == context.player.getId()) {
            arpy.stopPossession();
        }
    }
}
