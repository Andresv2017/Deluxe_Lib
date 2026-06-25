package net.darkblade.deluxelib.mixin.accessor;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.NotNull;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(LivingEntityRenderer.class)
public interface LivingEntityRendererAccessor {
    @Invoker("setupRotations")
    void invokeSetupRotations(@NotNull LivingEntity entity, @NotNull PoseStack matrix, float ageInTicks, float yaw, float partialTick);

    @Invoker("scale")
    void invokeScale(@NotNull LivingEntity entity, @NotNull PoseStack matrix, float partialTick);

    @Invoker("getBob")
    float invokeGetBob(@NotNull LivingEntity entity, float partialTick);
}
