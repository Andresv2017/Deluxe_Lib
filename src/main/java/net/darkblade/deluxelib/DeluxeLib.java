package net.darkblade.deluxelib;

import net.darkblade.deluxelib.network.NetworkCreator;
import net.darkblade.deluxelib.network.packet.AnimationSyncClientboundPacket;
import net.darkblade.deluxelib.network.packet.AnimationSyncServerPacket;
import net.darkblade.deluxelib.test.TestRegistry;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

@Mod(DeluxeLib.ID)
public class DeluxeLib {
    public static final String ID = "deluxelib";
    public static final NetworkCreator NETWORK = NetworkCreator.create(ID, 1);

    public DeluxeLib(FMLJavaModLoadingContext context) {
        IEventBus modEventBus = context.getModEventBus();
        modEventBus.addListener(this::commonSetup);
        MinecraftForge.EVENT_BUS.register(this);
        TestRegistry.register(modEventBus);
    }

    private void commonSetup(final FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            NETWORK.regPacket(AnimationSyncClientboundPacket.class);
            NETWORK.regPacket(AnimationSyncServerPacket.class);
        });
    }
}
