package net.darkblade.deluxelib.client.anim;

import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;
import net.darkblade.deluxelib.anim.IAnimation;
import net.darkblade.deluxelib.anim.MobAnimator;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

@FieldDefaults(level = AccessLevel.PUBLIC)
@OnlyIn(Dist.CLIENT)
public class BlendState {
    String lastAnim, prevAnim;
    long prevAccum;
    float blend = 1.0F, lastAgeTicks = 0.0F;

    public void update(String currentName, long blendDuration, float ageInTicks, @NotNull MobAnimator<?> animator) {
        if (!Objects.equals(currentName, this.lastAnim)) {
            if (this.lastAnim != null) {
                try {
                    IAnimation last = animator.getByName(this.lastAnim);
                    if (Objects.equals(currentName, this.prevAnim)) {
                        // Reversed direction (e.g. walk→idle→walk): mirror the progress
                        // instead of jumping to 0, so there's no visible blip.
                        this.prevAnim = this.lastAnim;
                        this.prevAccum = last.getData().getAccumulatedTime();
                        this.lastAnim = currentName;
                        this.blend = 1.0F - this.blend;
                    } else {
                        this.prevAnim = this.lastAnim;
                        this.prevAccum = last.getData().getAccumulatedTime();
                        this.lastAnim = currentName;
                        this.blend = 0.0F;
                    }
                } catch (Exception ignored) {
                    this.prevAnim = null;
                    this.lastAnim = currentName;
                    this.blend = 0.0F;
                }
            } else {
                this.prevAnim = null;
                this.lastAnim = currentName;
                this.blend = 0.0F;
            }
        }
        float deltaTicks = Math.max(0, ageInTicks - this.lastAgeTicks);
        this.lastAgeTicks = ageInTicks;
        if (this.blend < 1.0F) {
            long deltaMs = (long) (deltaTicks * 1000.0F / 20.0F);
            if (blendDuration > 0) {
                this.blend = Math.min(1.0F, this.blend + (float) deltaMs / blendDuration);
            } else {
                this.blend = 1.0F;
            }
        }
    }

    public void resetPrev() {
        this.prevAnim = null;
        this.prevAccum = 0L;
    }
}
