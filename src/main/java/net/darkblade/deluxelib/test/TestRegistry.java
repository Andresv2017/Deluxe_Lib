package net.darkblade.deluxelib.test;

import net.darkblade.deluxelib.DeluxeLib;
import net.darkblade.deluxelib.spawn.DeluxeBiomeSpawns;
import net.minecraft.client.renderer.entity.EntityRenderers;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.biome.Biomes;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class TestRegistry {
    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES =
        DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, DeluxeLib.ID);

    public static final RegistryObject<EntityType<AthenianEntity>> ATHENIAN = ENTITY_TYPES.register("athenian",
        () -> EntityType.Builder.of(AthenianEntity::new, MobCategory.MONSTER)
            .sized(0.6F, 1.95F)
            .clientTrackingRange(8)
            .build("athenian")
    );

    public static final RegistryObject<EntityType<SpartanEntity>> SPARTAN = ENTITY_TYPES.register("spartan",
            () -> EntityType.Builder.of(SpartanEntity::new, MobCategory.MONSTER)
                    .sized(0.6F, 1.95F)
                    .clientTrackingRange(8)
                    .build("athenian")
    );

    public static final RegistryObject<EntityType<ArpyEntity>> ARPY = ENTITY_TYPES.register("arpy",
        () -> EntityType.Builder.<ArpyEntity>of(ArpyEntity::new, MobCategory.MONSTER)
            .sized(1.4F, 1.4F)
            .clientTrackingRange(8)
            .build("arpy")
    );

    public static void register(IEventBus bus) {
        ENTITY_TYPES.register(bus);
    }

    /**
     * Worked example of {@link DeluxeBiomeSpawns}. Must run during mod construction, same as
     * {@link #register}.
     */
    public static void registerGameplay() {
        DeluxeBiomeSpawns.builder(() -> ATHENIAN.get(), MobCategory.MONSTER)
            .spawnRate(20, 1, 2)
            .biomes(Biomes.PLAINS)
            .submit();
    }

    @Mod.EventBusSubscriber(modid = DeluxeLib.ID, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class CommonModEvents {
        @SubscribeEvent
        public static void onAttributes(EntityAttributeCreationEvent event) {
            event.put(ATHENIAN.get(), AthenianEntity.createAttributes().build());
            event.put(ARPY.get(), ArpyEntity.createAttributes().build());
            event.put(SPARTAN.get(), SpartanEntity.createAttributes().build());
        }
    }

    @Mod.EventBusSubscriber(modid = DeluxeLib.ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class ClientModEvents {
        @SubscribeEvent
        public static void onRegisterLayers(EntityRenderersEvent.RegisterLayerDefinitions event) {
            event.registerLayerDefinition(AthenianModel.LAYER_LOCATION, AthenianModel::createBodyLayer);
            event.registerLayerDefinition(ArpyModel.LAYER_LOCATION, ArpyModel::createBodyLayer);
            event.registerLayerDefinition(SpartanModel.LAYER_LOCATION, SpartanModel::createBodyLayer);
        }

        @SubscribeEvent
        public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
            event.registerEntityRenderer(ATHENIAN.get(), AthenianRenderer::new);
            event.registerEntityRenderer(ARPY.get(), ArpyRenderer::new);
            event.registerEntityRenderer(SPARTAN.get(), SpartanRenderer::new);
        }
    }

    private TestRegistry() {}
}
