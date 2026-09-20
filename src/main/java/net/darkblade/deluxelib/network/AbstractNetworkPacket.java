package net.darkblade.deluxelib.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;
import org.jetbrains.annotations.NotNull;

import java.util.function.Supplier;

/**
 * Base class for DeluxeLib packets. A subclass implements {@link #read}/{@link #write} plus the
 * side handler it cares about; {@link NetworkCreator} does the registration.
 *
 * <p>The {@code IPacket} interface this used to implement is gone: it declared
 * {@code encode}/{@code decode}/{@code handle} and had exactly one implementer, so it bought
 * nothing but a second file to keep in sync. The 26.1 branch dropped it for the same reason.
 *
 * <p>The three methods stay public because {@link NetworkCreator} hands them to Forge's
 * {@code SimpleChannel}: {@code encode} as a method reference, {@code decode} from
 * {@link NetworkCreator#decodeFast}, and {@code handle} from the registered consumer.
 */
public abstract class AbstractNetworkPacket<T extends AbstractNetworkPacket<T>> {

    public void encode(@NotNull FriendlyByteBuf buf) {
        this.write(new ExtendedFriendlyByteBuf(buf));
    }

    public void decode(@NotNull FriendlyByteBuf buf) {
        this.read(new ExtendedFriendlyByteBuf(buf));
    }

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

    /**
     * Gate checked before the packet is dispatched. Kept from the 1.20.1 branch: it hangs off
     * Forge's {@code handle()} path, which has no counterpart on the NeoForge side, and a
     * consumer's packet may be overriding it.
     */
    protected boolean canExecute(NetworkEvent.@NotNull Context ctx) {
        return true;
    }
}
