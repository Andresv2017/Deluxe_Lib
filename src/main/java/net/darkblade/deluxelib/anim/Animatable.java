package net.darkblade.deluxelib.anim;

import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.NotNull;

public interface Animatable<T extends LivingEntity> {
    @NotNull MobAnimator<T> animator();

    void registerAnimations();
}
