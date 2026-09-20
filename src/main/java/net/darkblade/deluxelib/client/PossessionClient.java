package net.darkblade.deluxelib.client;

import com.mojang.logging.LogUtils;
import net.darkblade.deluxelib.DeluxeLib;
import net.darkblade.deluxelib.entity.possession.Possessable;
import net.darkblade.deluxelib.network.packet.ActivatePossessionServerPacket;
import net.darkblade.deluxelib.network.packet.CancelPossessionServerPacket;
import net.darkblade.deluxelib.network.packet.PossessedInputServerPacket;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Client side of possession: the generic half, driving any {@link Possessable}.
 *
 * <ul>
 *   <li>Each client tick, looks for a {@link Possessable} whose {@link Possessable#getControllerId()}
 *       is this player. When found, moves the render camera onto it
 *       ({@link Minecraft#setCameraEntity}) so you see through it; when it clears (timer/cancel/death,
 *       synced via the EDA), restores the camera.</li>
 *   <li>While piloting, freezes the player body's own {@link ClientInput} so the standing body
 *       neither walks nor jumps, and forwards the raw WASD / space / shift keybinds to the server as
 *       {@link PossessedInputServerPacket} (which also carries this client's look rotation — the
 *       server player's own rotation is not usable while the camera sits on another entity — and
 *       the camera itself is additionally driven from the local look here, for zero-latency
 *       turning).</li>
 *   <li>Sessions are started and ended through {@link #requestActivate()} and
 *       {@link #requestCancel()}. <b>The keybind is deliberately not here</b> — which key starts a
 *       possession is game design, not infrastructure; the consumer owns it and calls these.</li>
 *   <li>Left click, right click and the mouse wheel are cancelled while possessing (to protect the
 *       frozen body) and dispatched to every registered {@link PossessionInputHandler}.</li>
 * </ul>
 *
 * The camera being the possessed entity is purely local render state — the server player never
 * moves, so the body stays safe and still on the ground (it's also made invulnerable server-side).
 */
@OnlyIn(Dist.CLIENT)
@Mod.EventBusSubscriber(modid = DeluxeLib.ID, value = Dist.CLIENT)
public final class PossessionClient {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** The entity this client is currently piloting, or {@code null}. Doubles as the "engaged" flag. */
    private static @Nullable Possessable possessedEntity;
    /** Camera perspective to restore when the possession ends (we force third-person during it). */
    private static @Nullable CameraType previousCameraType;
    /** Consumers wanting to act on the pilot's clicks — see {@link PossessionInputHandler}. */
    private static final List<PossessionInputHandler> HANDLERS = new ArrayList<>();

    /** The entity this client is piloting right now, or {@code null} when not possessing anything. */
    public static @Nullable LivingEntity possessed() {
        return possessedEntity == null ? null : possessedEntity.asEntity();
    }

    /**
     * Asks the server to start a possession session. No entity id is needed — the server finds the
     * candidate itself (for the demo owl, the nearest bonded companion). A no-op server-side if
     * there is nothing to possess or the implementor's own gates refuse.
     */
    public static void requestActivate() {
        DeluxeLib.NETWORK.sendToServer(new ActivatePossessionServerPacket());
    }

    /**
     * Asks the server to end the current session early. Takes no argument on purpose: this class
     * already knows what is being piloted. The server drops the controller id and we disengage on a
     * later tick, once that clears over the EDA.
     */
    public static void requestCancel() {
        Possessable current = possessedEntity;
        if (current != null) {
            DeluxeLib.NETWORK.sendToServer(new CancelPossessionServerPacket(current.asEntity().getId()));
        }
    }

    /**
     * Registers a handler for the pilot's clicks during a possession.
     *
     * <p>Safe to call from the parallel {@code FMLClientSetupEvent} dispatch: this method is
     * {@code synchronized}, so two consumer mods registering concurrently cannot lose an entry.
     */
    public static synchronized void registerInputHandler(PossessionInputHandler handler) {
        HANDLERS.add(handler);
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null) {
            disengage(mc);
            return;
        }

        Possessable controlled = findControlled(mc, player);
        if (controlled == null) {
            disengage(mc);
            return;
        }

        if (possessedEntity != controlled) {
            possessedEntity = controlled;
            // Auto third-person on take-over (and remember what to restore). Third-person also hides
            // the jitter of a fast server-driven camera far better than first person.
            previousCameraType = mc.options.getCameraType();
            mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
            mc.setCameraEntity(controlled.asEntity());
        }

        // Possession is third-person only (front or back) — first person risks the possessed entity's
        // own model obscuring the view, and the camera is server-driven (can jitter close up).
        // Checked every tick, not just on engage, since F5 can flip it to first-person mid-session;
        // snapping straight to THIRD_PERSON_BACK rather than cycling means a second F5 press from
        // THIRD_PERSON_FRONT bounces back to BACK instead of reaching FIRST_PERSON.
        if (mc.options.getCameraType() == CameraType.FIRST_PERSON) {
            mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
        }

        // Send the movement keys AND the current look rotation, so the server flies the possessed
        // entity exactly where this client is aiming (reading the server player's rotation is
        // unreliable while the camera is somewhere else). All six keys go out even when the
        // implementor ignores most of them — the demo owl only acts on W — because which ones matter
        // is the implementor's call, not this class's.
        Options o = mc.options;
        DeluxeLib.NETWORK.sendToServer(new PossessedInputServerPacket(
                        controlled.asEntity().getId(),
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
     * Writes the player's look onto the possessed entity, once per frame, before the camera is set
     * up. <b>This is what keeps the possessed creature in frame.</b>
     *
     * <p>{@code Camera.setup} builds the shot in this order: it reads the rotation off the
     * <em>camera entity</em>, puts the camera at its eyes, and then offsets it <em>backwards along
     * that rotation</em>. Forge fires {@link ViewportEvent.ComputeCameraAngles} afterwards, and that
     * event exposes only yaw/pitch/roll — it can change where the camera looks, never where it is.
     *
     * <p>So overriding the angle alone is not enough: the camera sits behind the <em>entity's</em>
     * rotation, which arrives from the server a tick late and byte-quantised, while looking along
     * the <em>player's</em>. Hold the mouse still and they agree; turn, and they diverge — the
     * creature slides out of shot, the faster the worse.
     *
     * <p>Two details make this work, and both were learned the hard way on this branch before:
     *
     * <ul>
     *   <li><b>The {@code O} fields are written too.</b> {@code getViewYRot(pt)} returns
     *       {@code lerp(pt, yRotO, yRot)}; writing only the current value lets the lerp smear back
     *       toward the stale server one, which is the jitter that got this technique discarded
     *       once already.</li>
     *   <li><b>{@code RenderTickEvent} at {@code START}, not {@code ClientTickEvent}.</b> That point
     *       in {@code Minecraft.runTick} falls after {@code mouseHandler.turnPlayer()} has applied
     *       this frame's mouse movement and before {@code gameRenderer.render()}. A per-tick write
     *       would trail the mouse by up to a whole tick, and {@code renderTickTime} is the same
     *       partial tick the renderer uses, so entity and camera agree to the frame.</li>
     * </ul>
     *
     * <p>26.1 needs none of this and has no counterpart: this is a 1.20.1-specific fix that this
     * library had already found once, for the arpy, and lost when possession was generalised.
     */
    @SubscribeEvent
    public static void onRenderTickStart(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.START || possessedEntity == null) {
            return;
        }
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        LivingEntity possessed = possessedEntity.asEntity();
        float pt = event.renderTickTime;
        float yaw = player.getViewYRot(pt);
        float pitch = player.getViewXRot(pt);
        possessed.setYRot(yaw);
        possessed.yRotO = yaw;
        possessed.setXRot(pitch);
        possessed.xRotO = pitch;
        // Body and head too, or the model twists against the flight direction.
        possessed.yBodyRot = yaw;
        possessed.yBodyRotO = yaw;
        possessed.yHeadRot = yaw;
        possessed.yHeadRotO = yaw;
    }

    /**
     * With the rotation prediction above in place this writes the same value the camera already
     * computed, so it is insurance rather than the fix: it keeps the final angle at full float
     * precision regardless of what the entity's byte-quantised rotation rounded to.
     */
    @SubscribeEvent
    public static void onComputeCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        if (possessedEntity == null) {
            return;
        }
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        // Drive the camera rotation straight from the local player's look, at full float precision and
        // per frame. The possessed entity's synced rotation is byte-quantized (~1.4°/step) and
        // interpolated, so using it for the camera stepped/jittered; this bypasses it entirely.
        float pt = (float) event.getPartialTick();
        event.setYaw(player.getViewYRot(pt));
        event.setPitch(player.getViewXRot(pt));
    }

    @SubscribeEvent
    public static void onMovementInput(MovementInputUpdateEvent event) {
        if (possessedEntity == null) {
            return;
        }
        // Freeze the body so it neither walks nor jumps while the other entity is piloted.
        // 26.1 needs a mixin here because its ClientInput keeps the horizontal movement in a
        // protected moveVector. 1.20.1's Input exposes every flag and both impulses as public
        // fields, so they are simply blanked — no accessor, no mixin.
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
    public static void onAttackClick(InputEvent.InteractionKeyMappingTriggered event) {
        LivingEntity target = possessed();
        if (target == null || !event.isAttack()) {
            return;
        }
        // Suppress the frozen body's own attack / block-break, then let the consumer decide what the
        // possessed entity does with the click instead.
        event.setCanceled(true);
        dispatch(handler -> handler.onAttack(target), "onAttack");
    }

    @SubscribeEvent
    public static void onUseClick(InputEvent.InteractionKeyMappingTriggered event) {
        LivingEntity target = possessed();
        if (target == null || !event.isUseItem()) {
            return;
        }
        // Suppress the frozen body's own item use / block placement, then dispatch.
        event.setCanceled(true);
        dispatch(handler -> handler.onUse(target), "onUse");
    }

    /**
     * Middle mouse button (the wheel). Handled at the raw {@link InputEvent.MouseButton.Pre} level
     * rather than through a keybind: the middle button is vanilla's pick-block, which has no
     * {@code isAttack()}-style hook of its own here, and cancelling the press outright is also what
     * stops the frozen body from pick-blocking whatever IT happens to be facing on the ground.
     * Nothing else on the wheel is suppressed — the guard only fires while this client is actually
     * piloting something.
     */
    @SubscribeEvent
    public static void onMouseButton(InputEvent.MouseButton.Pre event) {
        LivingEntity target = possessed();
        if (target == null
                || event.getButton() != GLFW.GLFW_MOUSE_BUTTON_MIDDLE
                || event.getAction() != GLFW.GLFW_PRESS) {
            return;
        }
        if (Minecraft.getInstance().screen != null) {
            return;   // a GUI is open — the click belongs to it
        }
        event.setCanceled(true);
        int button = event.getButton();
        dispatch(handler -> handler.onMouseButton(target, button), "onMouseButton");
    }

    /**
     * Runs {@code action} on every registered handler, isolating each one. Handlers are third-party
     * code running inside a client event listener: an unchecked throw from one would otherwise
     * propagate out of the listener, crash the client, and — worse for debugging — starve every
     * handler registered after it, including this mod's own. Log and carry on instead.
     */
    private static void dispatch(Consumer<PossessionInputHandler> action, String what) {
        for (PossessionInputHandler handler : HANDLERS) {
            try {
                action.accept(handler);
            } catch (Throwable t) {
                LOGGER.error("[DeluxeLib] possession input handler {} threw from {}",
                        handler.getClass().getName(), what, t);
            }
        }
    }

    @SubscribeEvent
    public static void onRenderGuiOverlay(RenderGuiOverlayEvent.Pre event) {
        if (possessedEntity == null) {
            return;
        }
        // While piloting, hide the bottom-center XP HUD — it belongs to the standing body, not the
        // entity being piloted.
        //
        // 26.1 hides one merged "contextual info bar" layer (plus its background) and a separate
        // level-number layer. 1.20.1 predates that merge: the XP bar and the jump bar are still two
        // distinct overlays occupying the same slot, so both are hidden here to cover what the single
        // merged layer covers there.
        if (event.getOverlay() == VanillaGuiOverlay.EXPERIENCE_BAR.type()
                || event.getOverlay() == VanillaGuiOverlay.JUMP_BAR.type()) {
            event.setCanceled(true);
        }
    }

    private static @Nullable Possessable findControlled(Minecraft mc, LocalPlayer player) {
        int myId = player.getId();
        for (Entity entity : mc.level.entitiesForRendering()) {
            // The LivingEntity check is not redundant with the Possessable one: the interface
            // *requires* implementors to be living, but a foreign mod can violate that and compile
            // fine. Without this guard, asEntity()'s cast would throw ClassCastException from inside
            // a client tick listener — i.e. a client crash caused by someone else's contract break.
            // With it, the illegal implementor is simply never picked up.
            if (entity instanceof LivingEntity && entity instanceof Possessable possessable
                    && possessable.getControllerId() == myId) {
                return possessable;
            }
        }
        return null;
    }

    private static void disengage(Minecraft mc) {
        if (possessedEntity != null) {
            possessedEntity = null;
            mc.setCameraEntity(mc.player);
            if (previousCameraType != null) {
                mc.options.setCameraType(previousCameraType);
                previousCameraType = null;
            }
        }
    }

    private PossessionClient() {}
}
