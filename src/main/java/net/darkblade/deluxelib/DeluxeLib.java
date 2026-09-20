package net.darkblade.deluxelib;

import net.darkblade.deluxelib.network.NetworkCreator;
import net.darkblade.deluxelib.network.packet.AnimationSyncClientboundPacket;
import net.darkblade.deluxelib.network.packet.AnimationSyncServerPacket;
import net.darkblade.deluxelib.network.packet.CameraShakeClientboundPacket;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

/**
 * Entry point. The library registers no content of its own: no entities, no blocks, no items —
 * only the shared packets its subsystems need.
 *
 * <p>It used to ship three demo mobs behind a {@code deluxelib.testContent} flag. They are gone:
 * the worked examples live in the consuming mod now, which is where a library's example content
 * belongs. The data providers in {@code net.darkblade.deluxelib.datagen} stayed — they are API a
 * consumer wires into its own {@code GatherDataEvent}, not something this class runs.
 */
@Mod(DeluxeLib.ID)
public class DeluxeLib {
    public static final String ID = "deluxelib";
    public static final NetworkCreator NETWORK = NetworkCreator.create(ID, 1);

    public DeluxeLib(FMLJavaModLoadingContext context) {
        IEventBus modEventBus = context.getModEventBus();
        modEventBus.addListener(this::commonSetup);
        MinecraftForge.EVENT_BUS.register(this);
    }

    private void commonSetup(final FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            NETWORK.regPacket(AnimationSyncClientboundPacket.class);
            NETWORK.regPacket(AnimationSyncServerPacket.class);
            NETWORK.regPacket(CameraShakeClientboundPacket.class);
        });
    }
}
