package net.darkblade.deluxelib.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.darkblade.deluxelib.DeluxeLib;
import net.darkblade.deluxelib.network.packet.ArpyAttackServerPacket;
import net.darkblade.deluxelib.network.packet.ArpyCancelPossessionServerPacket;
import net.darkblade.deluxelib.network.packet.ArpyInputServerPacket;
import net.darkblade.deluxelib.test.ArpyEntity;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * Client side of arpy possession.
 *
 * <ul>
 *   <li>Each client tick, looks for an arpy whose {@code CONTROLLER_ID} is this player. When found,
 *       moves the render camera onto it ({@link Minecraft#setCameraEntity}) so you see through the
 *       arpy; when it clears (timer / cancel / death, synced via the EDA), restores the camera and
 *       the previous perspective.</li>
 *   <li>While piloting, freezes the player body's own {@link Input} so the standing body neither
 *       walks nor jumps, and forwards the raw movement keys plus the current look rotation to the
 *       server as {@link ArpyInputServerPacket}.</li>
 *   <li>Left click fires the arpy's dive strike instead of the body's own attack.</li>
 *   <li>The view is locked to third person for the whole session, so the arpy stays visible.</li>
 *   <li>{@link #TOGGLE_KEY} is the only way to end a session voluntarily — there is no timer.
 *       It does <em>not</em> start one: possession begins by right-clicking the arpy itself.</li>
 * </ul>
 *
 * The camera being the arpy is purely local render state — the server player never moves, so the
 * body stays still on the ground (it's also made invulnerable server-side by
 * {@code PossessionEvents}). {@code ServerPlayer#setCamera} is deliberately NOT used: it snaps the
 * body onto the camera entity every tick, which would drag it along into whatever the arpy flies into.
 */
@OnlyIn(Dist.CLIENT)
public final class ArpyPossessionClient {

    /**
     * Attaches the possession handlers. Called from {@code TestRegistry} rather than through
     * {@code @Mod.EventBusSubscriber}, because this is demo content tied to the arpy: an
     * annotation-driven subscriber would attach unconditionally, and a mod merely depending on
     * DeluxeLib would find "Athena's Sight" bound to H in its players' Options &gt; Controls.
     */
    public static void registerListeners(@NotNull IEventBus modBus) {
        modBus.addListener(ModEvents::onRegisterKeyMappings);
        MinecraftForge.EVENT_BUS.register(ArpyPossessionClient.class);
    }

    /** Ends an active possession early. Pressed while free it does nothing — you start a session by
     * right-clicking the arpy, not with a keybind. */
    public static final KeyMapping TOGGLE_KEY = new KeyMapping(
            "key.deluxelib.athena_sight",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_H,
            KeyMapping.CATEGORY_GAMEPLAY);

    /** The arpy this client is currently piloting, or {@code null}. Doubles as the "engaged" flag. */
    private static @Nullable ArpyEntity possessedArpy;
    /** Camera perspective to restore when the possession ends (we force third-person during it). */
    private static @Nullable CameraType previousCameraType;

    @SubscribeEvent
    public static void onClientTick(TickEvent.@NotNull ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null) {
            disengage(mc);
            return;
        }

        ArpyEntity arpy = findControlledArpy(mc, player);
        if (arpy == null) {
            disengage(mc);
            // Drain any presses so a key held down while not piloting can't fire the moment a
            // session starts.
            while (TOGGLE_KEY.consumeClick()) {
                // no-op: the toggle only ends sessions
            }
            return;
        }

        if (possessedArpy != arpy) {
            possessedArpy = arpy;
            // Auto third-person on take-over (and remember what to restore). Third person also
            // hides the jitter of a fast server-driven camera far better than first person does.
            previousCameraType = mc.options.getCameraType();
            mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
            mc.setCameraEntity(arpy);
        }

        // Third person only, for the whole session: in first person the camera sits inside the
        // arpy's own model, so you cannot see the thing you are flying. Checked every tick rather
        // than only on take-over, because F5 can flip it mid-session. Snapping straight to
        // THIRD_PERSON_BACK (instead of restoring "the previous one") means a second F5 press from
        // THIRD_PERSON_FRONT bounces back to BACK instead of ever reaching first person — so both
        // third-person views stay freely usable and only first person is locked out.
        if (mc.options.getCameraType() == CameraType.FIRST_PERSON) {
            mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
        }

        boolean cancelled = false;
        while (TOGGLE_KEY.consumeClick()) {
            DeluxeLib.NETWORK.sendToServer(new ArpyCancelPossessionServerPacket(arpy.getId()));
            cancelled = true;
        }
        if (cancelled) {
            return;   // the server drops CONTROLLER_ID; we disengage on a later tick
        }

        // Send the movement keys AND the current look rotation, so the server flies the arpy exactly
        // where this client is aiming. Only W is used server-side; the rest are sent but ignored.
        Options o = mc.options;
        DeluxeLib.NETWORK.sendToServer(new ArpyInputServerPacket(
                arpy.getId(),
                o.keyUp.isDown(),
                o.keyDown.isDown(),
                o.keyLeft.isDown(),
                o.keyRight.isDown(),
                o.keyJump.isDown(),
                o.keyShift.isDown(),
                player.getYRot(),
                player.getXRot()));
    }

    /**
     * Per-frame client-side prediction of the arpy's rotation: it is forced to match the local
     * player's aim exactly. This is what keeps the arpy centred in frame.
     *
     * <p>Vanilla's {@code Camera.setup} builds the third-person shot by taking the camera entity's
     * {@code getViewYRot}/{@code getViewXRot}, placing the camera at its eyes, and then moving
     * BACKWARD along that rotation. Forge only fires {@link ViewportEvent.ComputeCameraAngles}
     * afterwards, and that can change the camera's angle but not its position. So overriding the
     * angle alone left the camera parked behind the arpy's own rotation — which arrives from the
     * server a tick late and byte-quantized — while looking along the player's. Swing the mouse and
     * the two diverge, and the arpy slides out of shot.
     *
     * <p>Writing the rotation onto the entity fixes position and angle together, since both derive
     * from it. Both the current and previous-tick fields are written, so
     * {@code getViewYRot(partialTick)}'s lerp returns the value exactly instead of smearing back
     * toward the stale server one — which is what made a naive version of this jitter.
     *
     * <p>{@link TickEvent.RenderTickEvent} at {@code START} is the moment that works: it fires once
     * per frame from {@code Minecraft.runTick}, after {@code mouseHandler.turnPlayer()} has applied
     * this frame's mouse movement and before {@code gameRenderer.render()} sets the camera up. A
     * per-tick write would trail the mouse by up to a whole tick. {@code renderTickTime} is the same
     * partial tick the renderer then uses, so this and the camera agree to the frame.
     */
    @SubscribeEvent
    public static void onRenderTickStart(TickEvent.@NotNull RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.START || possessedArpy == null) {
            return;
        }
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        float pt = event.renderTickTime;
        float yaw = player.getViewYRot(pt);
        float pitch = player.getViewXRot(pt);
        possessedArpy.setYRot(yaw);
        possessedArpy.yRotO = yaw;
        possessedArpy.setXRot(pitch);
        possessedArpy.xRotO = pitch;
        // Body and head too, or the model twists against the flight direction.
        possessedArpy.yBodyRot = yaw;
        possessedArpy.yBodyRotO = yaw;
        possessedArpy.yHeadRot = yaw;
        possessedArpy.yHeadRotO = yaw;
    }

    @SubscribeEvent
    public static void onComputeCameraAngles(ViewportEvent.@NotNull ComputeCameraAngles event) {
        if (possessedArpy == null) {
            return;
        }
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        // With the rotation prediction above in place this now writes the same value the camera
        // already computed, so it is insurance rather than the fix: it guarantees the final camera
        // angle is the player's own full-precision look even if anything else perturbs the entity's
        // rotation between the render-tick write and camera setup. Same partial tick as there.
        float pt = (float) event.getPartialTick();
        event.setYaw(player.getViewYRot(pt));
        event.setPitch(player.getViewXRot(pt));
    }

    @SubscribeEvent
    public static void onMovementInput(@NotNull MovementInputUpdateEvent event) {
        if (possessedArpy == null) {
            return;
        }
        // Freeze the body: blank every key flag and both impulses, so the standing body neither
        // walks, jumps nor sneaks while the arpy is piloted. All eight fields are public in 1.20.1,
        // so no accessor mixin is needed.
        Input input = event.getInput();
        input.up = false;
        input.down = false;
        input.left = false;
        input.right = false;
        input.jumping = false;
        input.shiftKeyDown = false;
        input.forwardImpulse = 0.0F;
        input.leftImpulse = 0.0F;
    }

    @SubscribeEvent
    public static void onAttackClick(InputEvent.@NotNull InteractionKeyMappingTriggered event) {
        if (possessedArpy == null || !event.isAttack()) {
            return;
        }
        // Suppress the frozen body's own attack / block-break, and fire the arpy's dive strike
        // instead. setSwingHand(false) matters as much as the cancel: Minecraft#startAttack checks
        // shouldSwingHand() OUTSIDE the isCanceled() guard, so cancelling alone would still make the
        // frozen body swing its arm on every click (and, via continueAttack, spawn block-hit particles).
        event.setCanceled(true);
        event.setSwingHand(false);
        DeluxeLib.NETWORK.sendToServer(new ArpyAttackServerPacket(possessedArpy.getId()));
    }

    @SubscribeEvent
    public static void onRenderGuiOverlay(RenderGuiOverlayEvent.@NotNull Pre event) {
        if (possessedArpy == null) {
            return;
        }
        // While piloting, hide the bottom-centre bars — they belong to the standing body, not the arpy.
        if (event.getOverlay() == VanillaGuiOverlay.EXPERIENCE_BAR.type()
                || event.getOverlay() == VanillaGuiOverlay.JUMP_BAR.type()) {
            event.setCanceled(true);
        }
    }

    private static @Nullable ArpyEntity findControlledArpy(@NotNull Minecraft mc, @NotNull LocalPlayer player) {
        if (mc.level == null) {
            return null;
        }
        int myId = player.getId();
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (entity instanceof ArpyEntity arpy && arpy.getControllerId() == myId) {
                return arpy;
            }
        }
        return null;
    }

    private static void disengage(@NotNull Minecraft mc) {
        if (possessedArpy != null) {
            possessedArpy = null;
            mc.setCameraEntity(mc.player);
            if (previousCameraType != null) {
                mc.options.setCameraType(previousCameraType);
                previousCameraType = null;
            }
        }
    }

    private ArpyPossessionClient() {}

    /** Mod-bus half: registers the toggle keybind. {@link RegisterKeyMappingsEvent} implements
     * {@code IModBusEvent}, so it will never fire on the Forge bus the outer class listens to. */
    @OnlyIn(Dist.CLIENT)
    public static final class ModEvents {

        public static void onRegisterKeyMappings(@NotNull RegisterKeyMappingsEvent event) {
            event.register(TOGGLE_KEY);
        }

        private ModEvents() {}
    }
}
