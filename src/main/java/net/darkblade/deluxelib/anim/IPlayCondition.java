package net.darkblade.deluxelib.anim;

import org.jetbrains.annotations.NotNull;

@FunctionalInterface
public interface IPlayCondition {
    boolean canPlay(@NotNull BaseAnimation anim);
}
