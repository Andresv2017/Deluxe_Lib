package net.darkblade.deluxelib.network;

import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import net.minecraftforge.network.NetworkEvent;
import org.jetbrains.annotations.NotNull;

@FieldDefaults(level = AccessLevel.PROTECTED, makeFinal = true)
@RequiredArgsConstructor
public abstract class PacketContext {
    NetworkEvent.Context ctx;

    public NetworkEvent.@NotNull Context getRaw() {
        return this.ctx;
    }

    public boolean isClient() {
        return this.ctx.getDirection().getReceptionSide().isClient();
    }

    public boolean isServer() {
        return this.ctx.getDirection().getReceptionSide().isServer();
    }
}
