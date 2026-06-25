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
public class AnimData extends AnimationState {
    final Supplier<Object> clientAnimSupplier;
    @Setter
    @Nullable
    LivingEntity entity;
    @Setter
    @Getter
    boolean noBlendAtEnd = false;

    public Object getDefinition() {
        return this.clientAnimSupplier.get();
    }

    public void reset() {
        this.accumulatedTime = 0L;
        this.lastTime = 0L;
    }
}
