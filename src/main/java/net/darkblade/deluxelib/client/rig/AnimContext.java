package net.darkblade.deluxelib.client.rig;

import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

@OnlyIn(Dist.CLIENT)
public record AnimContext(
        float limbSwing,
        float limbSwingAmount,
        float ageInTicks,
        float headYaw,
        float headPitch,
        float partialTick
) {
    public static AnimContext of(float limbSwing, float limbSwingAmount, float ageInTicks,
                                 float headYaw, float headPitch) {
        return new AnimContext(limbSwing, limbSwingAmount, ageInTicks, headYaw, headPitch,
                Minecraft.getInstance().getFrameTime());
    }
}
