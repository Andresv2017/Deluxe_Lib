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
public final class BlendLayer {
    int id;
    Map<String, Animation> anims = new LinkedHashMap<>();

    public @NotNull Animation current() {
        return this.anims.values().stream().filter(Animation::isPlaying).min(Comparator.comparingInt(Animation::getPriority)).orElse(MobAnimator.EMPTY);
    }
}
