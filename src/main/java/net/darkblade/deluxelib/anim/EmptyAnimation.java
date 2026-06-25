package net.darkblade.deluxelib.anim;

import org.jetbrains.annotations.NotNull;

public final class EmptyAnimation extends BaseAnimation {
    public static final EmptyAnimation INSTANCE = new EmptyAnimation();

    public EmptyAnimation() {
        super("", MobAnimator.EMPTY_DATA, Loop.ONCE, -1, -1, 0.0F);
    }

    @Override
    public @NotNull String getName() {
        return "empty";
    }

    @Override
    public boolean canPlay() {
        return true;
    }

    @Override
    public boolean isPlaying() {
        return false;
    }

    @Override
    public @NotNull Loop getLoop() {
        return Loop.ONCE;
    }

    @Override
    public @NotNull AnimData getData() {
        return MobAnimator.EMPTY_DATA;
    }

    @Override
    public void start() {
    }

    @Override
    public void tick(int tick) {
    }

    @Override
    public void stop() {
    }

    @Override
    public boolean canInterrupt() {
        return true;
    }

    @Override
    public int getPriority() {
        return -1;
    }

    @Override
    public int getLayer() {
        return -1;
    }

    @Override
    public @NotNull String toString() {
        return "Empty Animation";
    }
}
