package net.darkblade.deluxelib.client.model;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Mob;
import net.darkblade.deluxelib.math.Interpolation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.NotNull;

@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Getter
public final class Tail {
    final Mob mob;
    @OnlyIn(Dist.CLIENT)
    float tailRot, tailRotO = 0.0F;

    @OnlyIn(Dist.CLIENT)
    public void update(float alpha) {
        this.tailRotO = this.tailRot;
        this.tailRot += (-(this.mob.yBodyRot - this.mob.yBodyRotO) - this.tailRot) * alpha;
    }

    public float getLerped() {
        return this.tailRotO + (this.tailRot - this.tailRotO) * Minecraft.getInstance().getPartialTick();
    }
}
