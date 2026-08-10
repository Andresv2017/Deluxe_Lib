package net.darkblade.deluxelib.test;

import net.darkblade.deluxelib.DeluxeLib;
import net.darkblade.deluxelib.spawn.DeluxeBiomeSpawns;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.biome.Biomes;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * Demo mobs for the library. Registered only when {@link DeluxeLib#TEST_CONTENT} is on, so a mod
 * depending on DeluxeLib doesn't ship them to its players.
 *
 * <p>The listeners here are attached by hand from {@link #register(IEventBus)} rather than through
 * {@code @Mod.EventBusSubscriber}: annotation-driven subscribers are attached at class-scan time and
 * would fire regardless of the flag, and {@code onAttributes} would then throw resolving
 * {@code ATHENIAN.get()} on a {@link DeferredRegister} that was never registered.
 */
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
        bus.addListener(CommonModEvents::onAttributes);
        // Guarded so the client-only class is never loaded on a dedicated server: the method
        // reference's invokedynamic only resolves if this branch actually runs.
        if (FMLEnvironment.dist.isClient()) {
            bus.addListener(ClientModEvents::onRegisterLayers);
            bus.addListener(ClientModEvents::onRegisterRenderers);
            // Arpy possession is demo content too, and its keybind would otherwise show up in every
            // consumer's Options > Controls. It lives in the client package rather than here only
            // for historical reasons — see the follow-up note in the phase 0 commit.
            net.darkblade.deluxelib.client.ArpyPossessionClient.registerListeners(bus);
        }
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

    public static final class CommonModEvents {
        public static void onAttributes(EntityAttributeCreationEvent event) {
            event.put(ATHENIAN.get(), AthenianEntity.createAttributes().build());
            event.put(ARPY.get(), ArpyEntity.createAttributes().build());
            event.put(SPARTAN.get(), SpartanEntity.createAttributes().build());
        }
    }

    public static final class ClientModEvents {
        public static void onRegisterLayers(EntityRenderersEvent.RegisterLayerDefinitions event) {
            event.registerLayerDefinition(AthenianModel.LAYER_LOCATION, AthenianModel::createBodyLayer);
            event.registerLayerDefinition(ArpyModel.LAYER_LOCATION, ArpyModel::createBodyLayer);
            event.registerLayerDefinition(SpartanModel.LAYER_LOCATION, SpartanModel::createBodyLayer);
        }

        public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
            event.registerEntityRenderer(ATHENIAN.get(), AthenianRenderer::new);
            event.registerEntityRenderer(ARPY.get(), ArpyRenderer::new);
            event.registerEntityRenderer(SPARTAN.get(), SpartanRenderer::new);
        }
    }

    private TestRegistry() {}
}
