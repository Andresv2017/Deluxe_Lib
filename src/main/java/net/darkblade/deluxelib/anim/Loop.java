package net.darkblade.deluxelib.anim;

public enum Loop {
    PLAY_ONCE,
    REPEATING;

    public boolean repeats() {
        return this == REPEATING;
    }
}
