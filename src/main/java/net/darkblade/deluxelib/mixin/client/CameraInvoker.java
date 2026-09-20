package net.darkblade.deluxelib.mixin.client;

import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Exposes {@link Camera}'s protected {@code move} so
 * {@link net.darkblade.deluxelib.client.camera.CameraShaker} can nudge the camera each frame.
 * Client-only.
 *
 * <p>Replaces this branch's former {@code CameraAccess}, which reached the same method by
 * reflection on its SRG name. An invoker is strictly better here: the lookup happens once at class
 * load instead of being wrapped in availability checks and one-shot error logging on a path that
 * runs every frame, and a signature change fails loudly at load time instead of silently disabling
 * camera shake at runtime.
 *
 * <p>1.20.1 takes {@code double}s; the 26.1 branch takes {@code float}s. Same method, same argument
 * order (forward, up, right) — only the width differs.
 */
@Mixin(Camera.class)
public interface CameraInvoker {

    @Invoker("move")
    void deluxelib$move(double forwards, double up, double right);
}
