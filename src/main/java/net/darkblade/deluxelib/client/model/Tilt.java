package net.darkblade.deluxelib.client.model;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.experimental.NonFinal;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;
import net.darkblade.deluxelib.math.Interpolation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.NotNull;

@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@Getter
public final class Tilt {
    Mob mob;
    float maxAngle;
    float speed;
    boolean reversed;
    @NonFinal
    @OnlyIn(Dist.CLIENT)
    float roll, rollO = 0.0F;

    @OnlyIn(Dist.CLIENT)
    public void update(@NotNull Interpolation interpolation, float alpha) {
        this.rollO = this.roll;
        // wrapDegrees prevents a spike when yRot is normalised externally (e.g. by a network packet).
        float deltaYaw = Mth.wrapDegrees(this.mob.getYRot() - this.mob.yRotO);
        float target = Math.max(-this.maxAngle, Math.min(this.maxAngle, deltaYaw * 0.1F));
        if (this.reversed) {
            target = -target;
        }
        this.roll = interpolation.interpolate(this.roll, target, this.speed * alpha);
    }

    public float getLerpedRoll() {
        return this.rollO + (this.roll - this.rollO) * Minecraft.getInstance().getPartialTick();
    }
}
