package net.darkblade.deluxelib.network.packet;

import net.darkblade.deluxelib.entity.perch.Perchable;
import net.darkblade.deluxelib.network.AbstractNetworkPacket;
import net.darkblade.deluxelib.network.ExtendedFriendlyByteBuf;
import net.darkblade.deluxelib.network.PacketSide;
import net.darkblade.deluxelib.network.ServerPacketContext;
import net.darkblade.deluxelib.network.Side;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.NotNull;

/**
 * Client → server: release whatever {@link Perchable} is perched on the sending player.
 *
 * <p>Carries no entity id, deliberately. A perched entity's hitbox tracks its real position a tick
 * behind the arm-welded render ({@code PerchClient}), so requiring a precise click on it would be
 * fiddly — the server finds it by area instead (see {@link Perchable#perchedOn}), which lets the
 * consumer bind this to any gesture at all. {@code PerchClient.requestDismount()} sends it.
 *
 * <p>The server only confirms that the found entity reports this player as its perch target;
 * everything else — ownership, whether a session is in progress — is re-checked by
 * {@link Perchable#tryStopPerching}, which is the implementor's own gate.
 */
@PacketSide(side = Side.SERVER)
public final class DismountPerchServerPacket extends AbstractNetworkPacket<DismountPerchServerPacket> {

    @Override
    protected void read(@NotNull ExtendedFriendlyByteBuf buf) {
    }

    @Override
    protected void write(@NotNull ExtendedFriendlyByteBuf buf) {
    }

    @Override
    protected void executeServer(@NotNull ServerPacketContext context) {
        ServerLevel level = context.level;
        ServerPlayer player = context.player;
        if (level == null || player == null) {
            return;
        }
        Perchable perched = Perchable.perchedOn(level, player);
        if (perched != null) {
            perched.tryStopPerching(player);
        }
    }

    public DismountPerchServerPacket() {}
}
