package net.darkblade.deluxelib.anim;

import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.NotNull;

public interface IAnimateable<T extends LivingEntity> {
    @NotNull MobAnimator<T> getAnimator();

    void initAnimations();
}
