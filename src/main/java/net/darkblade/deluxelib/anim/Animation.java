package net.darkblade.deluxelib.anim;

import org.jetbrains.annotations.NotNull;

public interface Animation {
    @NotNull String getName();

    boolean canPlay();

    boolean canInterrupt();

    int getPriority();

    int getLayer();

    void tick(int tick);

    void start();

    void stop();

    boolean isPlaying();

    @NotNull Loop getLoop();

    @NotNull AnimSource source();
}
