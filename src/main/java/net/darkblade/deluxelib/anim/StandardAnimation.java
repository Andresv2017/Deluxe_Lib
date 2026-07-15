package net.darkblade.deluxelib.anim;

import org.jetbrains.annotations.NotNull;

public class StandardAnimation extends BaseAnimation {
    public StandardAnimation(@NotNull String name, @NotNull AnimSource data, @NotNull Loop loop, int layer, int priority, float duration) {
        super(name, data, loop, layer, priority, duration);
    }
}
