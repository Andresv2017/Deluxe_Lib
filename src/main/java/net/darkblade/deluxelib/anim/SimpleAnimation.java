package net.darkblade.deluxelib.anim;

import org.jetbrains.annotations.NotNull;

public class SimpleAnimation extends BaseAnimation {
    public SimpleAnimation(@NotNull String name, @NotNull AnimData data, @NotNull Loop loop, int layer, int priority, float duration) {
        super(name, data, loop, layer, priority, duration);
    }
}
