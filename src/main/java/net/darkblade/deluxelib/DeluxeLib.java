package net.darkblade.deluxelib;

import net.darkblade.deluxelib.network.NetworkCreator;
import net.darkblade.deluxelib.network.packet.AnimationSyncClientboundPacket;
import net.darkblade.deluxelib.network.packet.AnimationSyncServerPacket;
import net.darkblade.deluxelib.network.packet.ArpyAttackServerPacket;
import net.darkblade.deluxelib.network.packet.ArpyCancelPossessionServerPacket;
import net.darkblade.deluxelib.network.packet.ArpyInputServerPacket;
import net.darkblade.deluxelib.network.packet.CameraShakeClientboundPacket;
import net.darkblade.deluxelib.test.TestDatagen;
import net.darkblade.deluxelib.test.TestRegistry;
import net.minecraft.data.DataGenerator;
import net.minecraft.data.PackOutput;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.data.event.GatherDataEvent;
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
        modEventBus.addListener(this::gatherData);
        MinecraftForge.EVENT_BUS.register(this);
        TestRegistry.register(modEventBus);
        TestRegistry.registerGameplay();
    }

    private void commonSetup(final FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            NETWORK.regPacket(AnimationSyncClientboundPacket.class);
            NETWORK.regPacket(AnimationSyncServerPacket.class);
            NETWORK.regPacket(CameraShakeClientboundPacket.class);
            NETWORK.regPacket(ArpyInputServerPacket.class);
            NETWORK.regPacket(ArpyCancelPossessionServerPacket.class);
            NETWORK.regPacket(ArpyAttackServerPacket.class);
        });
    }

    private void gatherData(final GatherDataEvent event) {
        DataGenerator generator = event.getGenerator();
        PackOutput output = generator.getPackOutput();
        TestDatagen.register(generator, output, event);
    }
}
