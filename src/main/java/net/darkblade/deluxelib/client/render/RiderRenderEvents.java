package net.darkblade.deluxelib.client.render;

import net.darkblade.deluxelib.DeluxeLib;
import net.darkblade.deluxelib.client.anim.HumanoidPoseApplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.RegisterClientCommandsEvent;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Wires {@link RiderPoseHandler} into the render pipeline. Nothing here needs to be called
 * directly — both nested classes are picked up automatically via {@code @Mod.EventBusSubscriber}.
 *
 * <ul>
 *   <li>{@link RiderPoseEvent} (posted by {@code HumanoidModelMixin}) →
 *       {@link RiderPoseHandler#applyRiderPose}.</li>
 *   <li>{@link RiderRotationEvent} (posted by {@code RiderRotationsMixin}) → cancelled when
 *       {@link RiderPoseHandler#canApplyTo} claims the passenger, so vanilla's own yaw/lean
 *       rotation never fights {@link RiderPoseHandler#applyRiderTransform}.</li>
 *   <li>{@code RenderLivingEvent.Pre} → cancelled for a claimed passenger so the dispatcher's
 *       normal independent render is skipped; {@link RiderPassengerLayer} is the only thing that
 *       draws it (see {@link RiderRenderState}).</li>
 *   <li>{@code EntityRenderersEvent.AddLayers} → auto-attaches a {@link RiderPassengerLayer} to
 *       every renderer implementing {@link RiderPoseHandler}, so nothing needs to register it by
 *       hand.</li>
 * </ul>
 */
@OnlyIn(Dist.CLIENT)
public final class RiderRenderEvents {
    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();
    private static boolean loggedFirstPose;

    @Nullable
    private static RiderPoseHandler findHandler(@NotNull LivingEntity vehicle) {
        EntityRenderer<?> renderer = Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(vehicle);
        return renderer instanceof RiderPoseHandler handler ? handler : null;
    }

    private static <T extends LivingEntity> void dispatchPose(@NotNull RiderPoseHandler handler, @NotNull LivingEntity vehicle, @NotNull RiderPoseEvent<T> event) {
        handler.applyRiderPose(vehicle, event.model, event.entity);
    }

    private static <T extends LivingEntity> boolean claims(@NotNull RiderPoseHandler handler, @NotNull LivingEntity vehicle, @NotNull RiderRotationEvent<T> event) {
        return handler.canApplyTo(vehicle, event.entity);
    }

    @OnlyIn(Dist.CLIENT)
    @Mod.EventBusSubscriber(modid = DeluxeLib.ID, value = Dist.CLIENT)
    public static final class ForgeEvents {

        @SubscribeEvent
        public static void onRiderPose(@NotNull RiderPoseEvent<?> event) {
            if (!(event.entity.getVehicle() instanceof LivingEntity vehicle)) {
                HumanoidPoseApplier.clearIfNeeded(event.model);
                return;
            }
            RiderPoseHandler handler = findHandler(vehicle);
            if (handler == null) {
                // Not (or no longer) posed by anything — clean up any stray offset a pose left on
                // this model on a previous frame (e.g. right after dismounting). No-op when nothing
                // was ever applied to this model instance.
                HumanoidPoseApplier.clearIfNeeded(event.model);
                return;
            }
            if (!loggedFirstPose) {
                loggedFirstPose = true;
                LOGGER.info("[DLXRIDER] rider pose pipeline active: {} posing {}", handler.getClass().getSimpleName(), event.entity.getName().getString());
            }
            dispatchPose(handler, vehicle, event);
        }

        @SubscribeEvent
        public static void onRiderRotation(@NotNull RiderRotationEvent<?> event) {
            if (!(event.entity.getVehicle() instanceof LivingEntity vehicle)) return;
            RiderPoseHandler handler = findHandler(vehicle);
            if (handler != null && claims(handler, vehicle, event)) {
                event.setCanceled(true);
            }
        }

        @SubscribeEvent
        public static void onRenderPassengerPre(RenderLivingEvent.@NotNull Pre<LivingEntity, ?> event) {
            LivingEntity passenger = event.getEntity();
            if (!(passenger.getVehicle() instanceof LivingEntity vehicle) || findHandler(vehicle) == null) {
                return;
            }
            if (!RiderRenderState.consumePending(passenger.getUUID())) {
                event.setCanceled(true);
            }
        }

        @SubscribeEvent
        public static void onRegisterClientCommands(@NotNull RegisterClientCommandsEvent event) {
            event.getDispatcher().register(Commands.literal("riderpose")
                    .executes(ctx -> {
                        boolean enabled = RiderPoseTuner.toggle();
                        ctx.getSource().sendSuccess(() -> RiderPoseTuner.helpMessage(enabled), false);
                        return 1;
                    })
                    .then(Commands.literal("reset").executes(ctx -> {
                        RiderPoseTuner.reset();
                        ctx.getSource().sendSuccess(() -> Component.literal("[riderpose] offsets reset"), false);
                        return 1;
                    })));
        }

        @SubscribeEvent
        public static void onKeyInput(InputEvent.@NotNull Key event) {
            RiderPoseTuner.onKey(event.getKey(), event.getAction());
        }

        private ForgeEvents() {}
    }

    @OnlyIn(Dist.CLIENT)
    @Mod.EventBusSubscriber(modid = DeluxeLib.ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class ModEvents {

        @SubscribeEvent
        public static void onAddLayers(@NotNull EntityRenderersEvent.AddLayers event) {
            Minecraft.getInstance().getEntityRenderDispatcher().renderers.values().forEach(renderer -> {
                if (renderer instanceof LivingEntityRenderer<?, ?> livingRenderer && renderer instanceof RiderPoseHandler) {
                    addPassengerLayer(livingRenderer);
                }
            });
        }

        private static <T extends LivingEntity, M extends EntityModel<T>> void addPassengerLayer(@NotNull LivingEntityRenderer<T, M> renderer) {
            renderer.addLayer(new RiderPassengerLayer<>(renderer));
        }

        private ModEvents() {}
    }

    private RiderRenderEvents() {}
}
