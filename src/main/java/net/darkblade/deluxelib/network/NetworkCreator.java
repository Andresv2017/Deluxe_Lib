package net.darkblade.deluxelib.network;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.experimental.FieldDefaults;
import lombok.experimental.NonFinal;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public final class NetworkCreator {
    static Map<Class<?>, Supplier<?>> FACTORY_CACHE = new ConcurrentHashMap<>();
    @Getter
    SimpleChannel channel;
    Set<Class<?>> registeredPackets = new HashSet<>();
    @NonFinal
    int id = 0;

    private NetworkCreator(@NotNull ResourceLocation channelName, String protocolVersion) {
        this.channel = NetworkRegistry.ChannelBuilder.named(channelName)
                .clientAcceptedVersions(protocolVersion::equals)
                .serverAcceptedVersions(protocolVersion::equals)
                .networkProtocolVersion(() -> protocolVersion)
                .simpleChannel();
    }

    public static @NotNull NetworkCreator create(String modId, int version) {
        return create(modId, "main_channel", String.valueOf(version));
    }

    public static @NotNull NetworkCreator create(String modId, String channelName, String version) {
        return new NetworkCreator(new ResourceLocation(modId, channelName), version);
    }

    @SuppressWarnings("unchecked")
    public static <T extends AbstractNetworkPacket<T>> T decodeFast(Class<T> clazz, FriendlyByteBuf buf) {
        Supplier<T> factory = (Supplier<T>) FACTORY_CACHE.computeIfAbsent(clazz, c -> () -> ReflectUtils.instantiate(clazz));
        T packet = factory.get();
        packet.decode(buf);
        return packet;
    }

    @Contract("_ -> this")
    public <T extends AbstractNetworkPacket<T>> NetworkCreator regPacket(@NotNull Class<T> packetClazz) {
        if (this.registeredPackets.add(packetClazz)) {
            this.id++;
            int pId = this.id;
            PacketSide sideAnno = packetClazz.getAnnotation(PacketSide.class);
            Side side = sideAnno != null ? sideAnno.side() : Side.SERVER;
            Side finalSide = side;
            this.channel.registerMessage(pId, packetClazz, AbstractNetworkPacket::encode,
                    buf -> decodeFast(packetClazz, buf),
                    (msg, ctx) -> {
                        if (finalSide.matches(ctx.get().getDirection().getReceptionSide())) {
                            msg.handle(ctx);
                        }
                    });
        } else {
            throw new IllegalStateException("Packet: " + packetClazz.getName() + " already registered!");
        }
        return this;
    }

    public <P extends AbstractNetworkPacket<P>> void sendToServer(P packet) {
        this.channel.sendToServer(packet);
    }

    public <P extends AbstractNetworkPacket<P>> void sendToClient(@Nullable Player player, P packet) {
        if (player instanceof ServerPlayer serverPlayer) {
            this.channel.send(PacketDistributor.PLAYER.with(() -> serverPlayer), packet);
        }
    }

    public <P extends AbstractNetworkPacket<P>> void sendToPlayersInLevel(@NotNull ServerLevel level, @NotNull P packet) {
        this.channel.send(PacketDistributor.DIMENSION.with(level::dimension), packet);
    }
}
