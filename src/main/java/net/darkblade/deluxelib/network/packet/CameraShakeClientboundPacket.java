package net.darkblade.deluxelib.network.packet;

import net.darkblade.deluxelib.DeluxeLib;
import net.darkblade.deluxelib.camera.ShakeProfile;
import net.darkblade.deluxelib.client.camera.CameraShaker;
import net.darkblade.deluxelib.network.AbstractNetworkPacket;
import net.darkblade.deluxelib.network.ClientPacketContext;
import net.darkblade.deluxelib.network.ExtendedFriendlyByteBuf;
import net.darkblade.deluxelib.network.PacketSide;
import net.darkblade.deluxelib.network.Side;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.NotNull;

/**
 * Server-to-client trigger for a {@link CameraShaker} shake. Build a {@link ShakeProfile} on the server and
 * push it to one player ({@link #sendTo}) or everyone in a level ({@link #sendAround}).
 */
@PacketSide(side = Side.CLIENT)
public final class CameraShakeClientboundPacket extends AbstractNetworkPacket<CameraShakeClientboundPacket> {

    private ShakeProfile profile;
    private boolean replace;

    /** Required by the reflective decoder. */
    public CameraShakeClientboundPacket() {
    }

    public CameraShakeClientboundPacket(ShakeProfile profile, boolean replace) {
        this.profile = profile;
        this.replace = replace;
    }

    /** Sends a shake to a single player. */
    public static void sendTo(ServerPlayer player, ShakeProfile profile) {
        sendTo(player, profile, false);
    }

    public static void sendTo(ServerPlayer player, ShakeProfile profile, boolean replace) {
        DeluxeLib.NETWORK.sendToClient(player, new CameraShakeClientboundPacket(profile, replace));
    }

    /** Sends a shake to every player currently in {@code level}. */
    public static void sendAround(ServerLevel level, ShakeProfile profile) {
        sendAround(level, profile, false);
    }

    public static void sendAround(ServerLevel level, ShakeProfile profile, boolean replace) {
        DeluxeLib.NETWORK.sendToPlayersInLevel(level, new CameraShakeClientboundPacket(profile, replace));
    }

    @Override
    protected void read(@NotNull ExtendedFriendlyByteBuf buf) {
        this.profile = ShakeProfile.decode(buf);
        this.replace = buf.readBoolean();
    }

    @Override
    protected void write(@NotNull ExtendedFriendlyByteBuf buf) {
        this.profile.encode(buf);
        buf.writeBoolean(this.replace);
    }

    @Override
    protected void executeClient(@NotNull ClientPacketContext context) {
        CameraShaker.play(this.profile, this.replace);
    }

}
