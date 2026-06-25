package net.darkblade.deluxelib.network;

import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import org.jetbrains.annotations.NotNull;

@FieldDefaults(level = AccessLevel.PUBLIC, makeFinal = true)
public final class ServerPacketContext extends PacketContext {
    ServerPlayer player;
    ServerLevel level;

    public ServerPacketContext(NetworkEvent.@NotNull Context ctx) {
        super(ctx);
        this.player = ctx.getSender();
        this.level = this.player != null ? this.player.serverLevel() : null;
    }
}
