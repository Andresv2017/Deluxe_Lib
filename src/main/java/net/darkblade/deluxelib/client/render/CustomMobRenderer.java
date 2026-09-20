package net.darkblade.deluxelib.client.render;

import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.world.entity.Mob;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.NotNull;

/**
 * MobRenderer that turns off vanilla's death-flip rotation ({@code LivingEntityRenderer}'s
 * default {@link #getFlipDegrees} is 90°, applied in {@code setupRotations} proportional to
 * {@code deathTime}), so a mob with an authored death keyframe animation doesn't fight it with
 * the built-in corpse-flop tilt.
 *
 * <p>The other vanilla death artifact — the red/white hurt-overlay tint that persists for the
 * whole {@code deathTime > 0} window — isn't reachable from a subclass ({@code getOverlayCoords}
 * is invoked as a static reference from inside {@code LivingEntityRenderer.render()} itself, not
 * a virtual hook), so it's stripped separately by
 * {@link net.darkblade.deluxelib.mixin.client.LivingEntityRendererMixin}, shared by every
 * DeluxeLib mob regardless of which renderer base it uses.
 *
 * <p>Extend this instead of {@code MobRenderer} for any DeluxeLib mob that has a custom death
 * animation.
 */
@OnlyIn(Dist.CLIENT)
public abstract class CustomMobRenderer<T extends Mob, M extends EntityModel<T>>
        extends MobRenderer<T, M> {

    public CustomMobRenderer(EntityRendererProvider.Context context, M model, float shadowRadius) {
        super(context, model, shadowRadius);
    }

    @Override
    protected float getFlipDegrees(@NotNull T entity) {
        return 0.0F;
    }
}
