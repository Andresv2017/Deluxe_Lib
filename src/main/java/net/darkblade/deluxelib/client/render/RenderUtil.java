package net.darkblade.deluxelib.client.render;

import lombok.experimental.UtilityClass;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.NotNull;

import java.util.Optional;

@OnlyIn(Dist.CLIENT)
@UtilityClass
public class RenderUtil {
    private final Minecraft mc = Minecraft.getInstance();
    public final EntityRenderDispatcher DISPATCHER = mc.getEntityRenderDispatcher();

    public @NotNull Optional<EntityRenderer<?>> getRawRenderer(@NotNull Entity entity) {
        try {
            return Optional.of(DISPATCHER.getRenderer(entity));
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    public @NotNull Vec3 getInterpolatedPosition(@NotNull Entity entity, float partialTick) {
        return new Vec3(
                Mth.lerp(partialTick, entity.xOld, entity.getX()),
                Mth.lerp(partialTick, entity.yOld, entity.getY()),
                Mth.lerp(partialTick, entity.zOld, entity.getZ())
        );
    }
}
