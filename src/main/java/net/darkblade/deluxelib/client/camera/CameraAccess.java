package net.darkblade.deluxelib.client.camera;

import com.mojang.logging.LogUtils;
import net.minecraft.client.Camera;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;
import org.slf4j.Logger;

import java.lang.reflect.Method;

/**
 * Access to {@link Camera}'s protected mutators, for code that needs to nudge the live camera
 * (shake, ride offsets). Client-only.
 *
 * <p><b>Why reflection and not a Mixin {@code @Invoker}:</b> the refmap this library ships is written
 * in SRG names — the annotation processor emits SRG for both the default and {@code searge} sections.
 * Mixin resolves {@code @Inject}-style targets through Forge's runtime naming service, which
 * translates SRG to the dev mappings, but {@code @Invoker}/{@code @Accessor} targets are looked up
 * straight against the target class with no such translation. So in a <i>consumer's</i> dev
 * workspace, where {@code Camera} carries Parchment names, the SRG lookup finds nothing and the game
 * hard-crashes at boot with {@code InvalidAccessorException: No candidates were found matching
 * m_90568_(DDD)V}. It only works if that consumer sets {@code mixin.env.remapRefMap} plus
 * {@code mixin.env.refMapRemappingFile} on every run config. This library's own dev runs never hit it
 * because MixinGradle wires those two properties in automatically; downstream mods get no such help,
 * and requiring every consumer to patch their build script is not an acceptable contract for a
 * library.
 *
 * <p>{@link ObfuscationReflectionHelper} takes the SRG name and resolves it correctly in both dev and
 * production, needing no cooperation from the consumer's build script. If resolution ever fails (a
 * mapping change), calls degrade to a no-op instead of killing the game.
 *
 * <p><b>Do not add {@code @Accessor}/{@code @Invoker} mixins to this library</b> for the same reason —
 * put the member here instead.
 */
@OnlyIn(Dist.CLIENT)
public final class CameraAccess {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** {@code Camera.move(double, double, double)} — SRG {@code m_90568_}. */
    private static final Method MOVE = resolve();

    private static boolean invokeFailureLogged;

    private CameraAccess() {
    }

    private static Method resolve() {
        try {
            return ObfuscationReflectionHelper.findMethod(
                    Camera.class, "m_90568_", double.class, double.class, double.class);
        } catch (RuntimeException e) {
            LOGGER.error("DeluxeLib: could not resolve Camera.move(DDD)V — camera offsetting is disabled", e);
            return null;
        }
    }

    /**
     * Whether {@link #move} will actually do anything. Callers that accumulate state (queued shakes,
     * ride offsets) should check this before building up work that can never be applied.
     */
    public static boolean isAvailable() {
        return MOVE != null;
    }

    /**
     * Offsets the camera along its own look/up/left axes, exactly as vanilla's protected
     * {@code Camera.move} does. No-ops if the method could not be resolved.
     */
    public static void move(Camera camera, double dx, double dy, double dz) {
        if (MOVE == null || camera == null) {
            return;
        }
        try {
            MOVE.invoke(camera, dx, dy, dz);
        } catch (ReflectiveOperationException e) {
            // Logged once: callers run this every frame.
            if (!invokeFailureLogged) {
                invokeFailureLogged = true;
                LOGGER.error("DeluxeLib: Camera.move invocation failed — camera offsetting will not render", e);
            }
        }
    }
}
