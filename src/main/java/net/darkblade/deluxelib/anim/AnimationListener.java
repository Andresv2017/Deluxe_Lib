package net.darkblade.deluxelib.anim;

import org.jetbrains.annotations.NotNull;

public interface AnimationListener {
    default void onStart(@NotNull BaseAnimation anim) {
    }

    default void onTick(@NotNull BaseAnimation anim, int tick) {
    }

    default void onEnd(@NotNull BaseAnimation anim) {
    }
}
