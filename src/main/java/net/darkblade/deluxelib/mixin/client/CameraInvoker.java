package net.darkblade.deluxelib.mixin.client;

import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Exposes {@link Camera}'s protected {@code move} so the {@link net.darkblade.deluxelib.client.camera.CameraShaker}
 * can nudge the camera each frame. Client-only.
 */
@Mixin(Camera.class)
public interface CameraInvoker {

    @Invoker("move")
    void deluxelib$move(double dx, double dy, double dz);

}
