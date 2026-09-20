package net.darkblade.deluxelib.client;

import net.minecraft.world.entity.LivingEntity;

/**
 * Client-side hook for what a possessed entity <i>does</i> when the pilot clicks.
 *
 * <p>{@link PossessionClient} owns the input side of a possession session, and while one is active
 * it cancels left click, right click and the mouse wheel outright. That cancelling is not a policy
 * choice, it is body protection: the player's real body is standing frozen wherever the session
 * started, so an uncancelled attack would break the block in front of it, an uncancelled use would
 * eat the food or place the block in its hand, and an uncancelled middle click would pick-block
 * whatever it happens to be facing on the ground. That protection is infrastructure, so the library
 * does it, and it works even if nobody ever registers a handler.
 *
 * <p>Which is exactly why consumers cannot simply subscribe to those input events themselves: in
 * NeoForge a listener does not receive an already-cancelled event by default, so the library
 * cancelling first would silently starve every consumer listener. The library therefore cancels
 * <b>and</b> dispatches — the calls below are the dispatch.
 *
 * <p>Handlers are global, not per-entity: every registered handler is called for every possession.
 * Check that {@code possessed} is your own entity type before acting on it.
 *
 * @see PossessionClient#registerInputHandler(PossessionInputHandler)
 */
public interface PossessionInputHandler {

    /** Left click (the attack keybind) while possessing. */
    default void onAttack(LivingEntity possessed) {}

    /** Right click (the use-item keybind) while possessing. */
    default void onUse(LivingEntity possessed) {}

    /**
     * A raw mouse button press while possessing, for buttons that have no keybind hook of their own.
     * Currently only the middle button (mouse wheel) is dispatched here.
     *
     * @param button GLFW button code, e.g. {@code GLFW.GLFW_MOUSE_BUTTON_MIDDLE}
     */
    default void onMouseButton(LivingEntity possessed, int button) {}
}
