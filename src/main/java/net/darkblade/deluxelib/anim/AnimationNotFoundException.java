package net.darkblade.deluxelib.anim;

public class AnimationNotFoundException extends RuntimeException {
    public AnimationNotFoundException(String name) {
        super("Animation not found: " + name);
    }
}
