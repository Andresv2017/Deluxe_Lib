package net.darkblade.deluxelib.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;
import org.jetbrains.annotations.NotNull;

import java.util.function.Supplier;

public abstract class AbstractNetworkPacket<T extends AbstractNetworkPacket<T>> implements IPacket {
    @Override
    public void encode(@NotNull FriendlyByteBuf buf) {
        this.write(new ExtendedFriendlyByteBuf(buf));
    }

    @Override
    public void decode(@NotNull FriendlyByteBuf buf) {
        this.read(new ExtendedFriendlyByteBuf(buf));
    }

    @Override
    public void handle(@NotNull Supplier<NetworkEvent.Context> context) {
        NetworkEvent.Context ctx = context.get();
        if (this.canExecute(ctx)) {
            ctx.enqueueWork(() -> {
                if (ctx.getDirection().getReceptionSide().isServer()) {
                    this.executeServer(new ServerPacketContext(ctx));
                } else {
                    this.executeClient(new ClientPacketContext(ctx));
                }
            });
        }
        ctx.setPacketHandled(true);
    }

    protected void executeServer(@NotNull ServerPacketContext context) {
    }

    protected void executeClient(@NotNull ClientPacketContext context) {
    }

    protected abstract void read(@NotNull ExtendedFriendlyByteBuf buf);

    protected abstract void write(@NotNull ExtendedFriendlyByteBuf buf);

    protected boolean canExecute(NetworkEvent.@NotNull Context ctx) {
        return true;
    }
}
