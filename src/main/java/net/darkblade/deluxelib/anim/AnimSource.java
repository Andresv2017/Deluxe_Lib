package net.darkblade.deluxelib.anim;

import lombok.*;
import lombok.experimental.FieldDefaults;
import net.minecraft.world.entity.AnimationState;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.Nullable;

import java.util.function.Supplier;

@FieldDefaults(level = AccessLevel.PRIVATE)
@ToString
@RequiredArgsConstructor
public class AnimSource extends AnimationState {
    final Supplier<Object> clientAnimSupplier;
    @Setter
    @Nullable
    LivingEntity entity;
    @Setter
    @Getter
    boolean noBlendAtEnd = false;

    public Object definition() {
        return this.clientAnimSupplier.get();
    }

    public void reset() {
        this.accumulatedTime = 0L;
        this.lastTime = 0L;
    }

    /** Client-side visual clock seek — used when a blend resumes a looping clip out of its
     * fading stack, so the cycle continues from the pose currently being shown instead of
     * snapping to the (server-restarted) cycle start. */
    public void seekTo(long accumulatedMs) {
        this.accumulatedTime = accumulatedMs;
    }
}
