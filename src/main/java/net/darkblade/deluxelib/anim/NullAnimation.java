package net.darkblade.deluxelib.anim;

import org.jetbrains.annotations.NotNull;

public final class NullAnimation extends BaseAnimation {
    public static final NullAnimation INSTANCE = new NullAnimation();

    public NullAnimation() {
        super("", MobAnimator.EMPTY_SOURCE, Loop.PLAY_ONCE, -1, -1, 0.0F);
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
        return Loop.PLAY_ONCE;
    }

    @Override
    public @NotNull AnimSource source() {
        return MobAnimator.EMPTY_SOURCE;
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
        return "Null Animation";
    }
}
