package net.darkblade.deluxelib.client.render;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/**
 * Shared skeleton for the library's live, in-game NUMPAD debug tuners (perch/statue/rider-pose/
 * item-display offsets, etc.): gate on {@link #active}, route numpad presses to per-mode nudges,
 * show a status overlay after every recognised key, and print paste-ready values on {@code 0}.
 * Concrete tuners only supply what actually varies between them — how many modes they have, what
 * each key does per mode, and how to format the status/print text; {@code .} (reset) and {@code 0}
 * (print) are reserved here since every existing tuner already agrees on them.
 *
 * <p>A real (non-static) base class so subclasses can hold per-tuner instance state (current mode,
 * seeded overrides, etc.) via normal fields/overrides instead of duplicating the toggle/dispatch
 * plumbing. Each subclass keeps its own familiar public static {@code toggle()}/{@code isActive()}/
 * {@code onKey()} surface (needed since other classes call e.g. {@code RiderPoseTuner.onKey(...)} by
 * name) by delegating to a private singleton instance — deliberately trivial one-liners over
 * {@link #active} and {@link #handleInput}, not same-named overrides of them: a subclass cannot
 * declare a static method with the same name+signature as an inherited instance method, which is why
 * this base avoids also being named {@code toggle()}/{@code isActive()}/{@code onKey()} itself.
 */
public abstract class NumpadAxisTuner {
    /** Whether the tuner is currently accepting numpad input. Plain field, not a same-named method,
     * so subclasses' own static {@code toggle()}/{@code isActive()} wrappers don't collide with it. */
    protected boolean active;

    /** Extra gate beyond "active, no GUI open, player loaded" — e.g. "only while riding something"
     * or "only while a bonded companion is perched." Defaults to always allowed. */
    protected boolean canTune(Minecraft mc) {
        return true;
    }

    /** Resets every tunable value back to its baseline (compiled constant, zero offset, etc.). */
    protected abstract void resetValues();

    /** Handles one non-reserved numpad key (mode switches included, conventionally on
     * {@code KP_5}/{@code KP_MULTIPLY}/{@code KP_DIVIDE}) for whatever the tuner's current mode is.
     * Returns {@code false} if the key isn't recognised, so no status message is shown for it.
     *
     * <p>For the usual case — a mode whose keys just move values up and down — declare the bindings
     * with {@link #nudge(int, KeyAxis...)} instead of hand-writing a {@code switch}. */
    protected abstract boolean handleKey(int key);

    /** Applies a signed delta to whatever a declared {@link KeyAxis} controls. */
    @FunctionalInterface
    public interface Nudge {
        void by(float delta);
    }

    /**
     * Two opposed numpad keys bound to one tunable quantity: pressing {@code decreaseKey} applies
     * {@code -step}, {@code increaseKey} applies {@code +step}.
     *
     * <p>Deliberately expressed as "apply a delta" rather than a getter/setter pair, because not
     * every axis is a plain field: some clamp ({@code v -> this.scale = Math.max(0.05F, scale() + v)}),
     * some move a whole vector at once ({@code v -> s.add(v, v, v)} for a uniform scale), and some
     * write through a live target object. One shape covers all of them.
     *
     * <p>Key conventions are <b>not</b> imposed here. Existing tuners disagree about which way
     * {@code KP_9}/{@code KP_3} moves Y — depending on whether they edit world space or a Y-down
     * model offset — and unifying them would silently change the feel of tools people already have
     * in their fingers. Each tuner declares its own pair order.
     */
    public record KeyAxis(int decreaseKey, int increaseKey, float step, Nudge nudge) {
        boolean apply(int key) {
            if (key == decreaseKey) {
                nudge.by(-step);
                return true;
            }
            if (key == increaseKey) {
                nudge.by(step);
                return true;
            }
            return false;
        }
    }

    /** Routes {@code key} through {@code axes} in order, returning {@code false} if none claims it —
     * exactly the contract {@link #handleKey} wants back. */
    protected static boolean nudge(int key, KeyAxis... axes) {
        for (KeyAxis axis : axes) {
            if (axis.apply(key)) {
                return true;
            }
        }
        return false;
    }

    /** Overlay message shown after every recognised key press. */
    protected abstract Component status();

    /** Chat message(s) with paste-ready values/code for {@code player}, shown on {@code 0}. */
    protected abstract void printValues(LocalPlayer player);

    /**
     * Routes one raw {@code InputEvent.Key} (key, action) to this tuner: ignores releases, requires
     * the tuner to be active with no open screen and a loaded player, lets {@link #canTune} veto,
     * then dispatches {@code .} to {@link #resetValues()}, {@code 0} to {@link #printValues}, and
     * everything else to {@link #handleKey}. Subclasses' public static {@code onKey(int, int)} calls
     * straight into this on their singleton instance.
     */
    protected final void handleInput(int key, int action) {
        if (!active || action == GLFW.GLFW_RELEASE) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null || mc.player == null || !canTune(mc)) {
            return;
        }
        boolean handled = true;
        switch (key) {
            case GLFW.GLFW_KEY_KP_DECIMAL -> resetValues();
            case GLFW.GLFW_KEY_KP_0 -> {
                printValues(mc.player);
                return;
            }
            default -> handled = handleKey(key);
        }
        if (handled) {
            mc.player.displayClientMessage(status(), true);
        }
    }
}
