package net.darkblade.deluxelib.client.anim;

import net.minecraft.client.animation.AnimationDefinition;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.NotNull;

@OnlyIn(Dist.CLIENT)
public record AnimSample(@NotNull AnimationDefinition definition, long accumulatedMs, float weight) {
}
