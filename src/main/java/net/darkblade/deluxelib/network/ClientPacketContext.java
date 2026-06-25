package net.darkblade.deluxelib.network;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.experimental.FieldDefaults;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

@Getter
@FieldDefaults(level = AccessLevel.PUBLIC, makeFinal = true)
public final class ClientPacketContext extends PacketContext {
    @Nullable
    Player player;
    @Nullable
    Level level;

    public ClientPacketContext(@NotNull NetworkEvent.Context ctx) {
        super(ctx);
        this.player = DistExecutor.safeCallWhenOn(Dist.CLIENT, () -> ClientNetworkAccessor::getClientPlayer);
        this.level = DistExecutor.safeCallWhenOn(Dist.CLIENT, () -> ClientNetworkAccessor::getClientLevel);
    }
}
