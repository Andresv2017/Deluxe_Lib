package net.darkblade.deluxelib.anim;

import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.jetbrains.annotations.NotNull;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;

@FieldDefaults(level = AccessLevel.PUBLIC, makeFinal = true)
@RequiredArgsConstructor
public final class AnimationLayer {
    int id;
    Map<String, IAnimation> anims = new LinkedHashMap<>();

    public @NotNull IAnimation getCurrent() {
        return this.anims.values().stream().filter(IAnimation::isPlaying).min(Comparator.comparingInt(IAnimation::getPriority)).orElse(MobAnimator.EMPTY);
    }
}
