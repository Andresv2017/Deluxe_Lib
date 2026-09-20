package net.darkblade.deluxelib.entity.perch;

import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Server-side registry of who is currently carrying a {@link Perchable} on their arm.
 *
 * <p>The authoritative state lives on the entity (its synced perch-target id); this map is the
 * reverse lookup, so code holding only a {@link Player} can answer "is this person's hand occupied?"
 * in O(1) instead of scanning the level. That matters because the one caller that needs it —
 * {@code InventoryFreeSlotMixin}, which keeps picked-up items out of the occupied hotbar slot —
 * sits on the path taken by <em>every item pickup in the game</em>, where an area query would be
 * indefensible.
 *
 * <p><b>Keeping it in sync is the implementor's job and the compiler cannot help.</b> Call
 * {@link #begin} when a perch starts and {@link #end} on <em>every</em> path that ends one: the
 * explicit release, the owner logging out or dying, and the perched entity dying or being removed
 * from the level. A missed {@code end} leaves that player with a hotbar slot the game quietly
 * refuses to put anything into, for the rest of the session — with nothing logged. Same obligation,
 * and same reasoning, as {@code PossessionManager}.
 *
 * <p>Only ever touched from the server thread, so a plain {@link HashMap} is safe.
 */
public final class PerchManager {
    private static final Map<UUID, Perchable> ACTIVE = new HashMap<>();

    /** Records that {@code perched} is riding {@code player}'s arm, occupying the hotbar slot they
     * had selected at the time. */
    public static void begin(Player player, Perchable perched, int slot) {
        ACTIVE.put(player.getUUID(), perched);
        OCCUPIED_SLOT.put(player.getUUID(), slot);
    }

    /**
     * Records a perch that occupies no hotbar slot — for creatures carried somewhere other than the
     * hand (head, shoulder, back), which leave both hands free. {@link #occupiedSlot} keeps
     * returning {@code -1} for this player, so item pickup is never redirected.
     */
    public static void begin(Player player, Perchable perched) {
        ACTIVE.put(player.getUUID(), perched);
        OCCUPIED_SLOT.remove(player.getUUID());
    }

    public static void end(Player player) {
        ACTIVE.remove(player.getUUID());
        OCCUPIED_SLOT.remove(player.getUUID());
    }

    /** The hotbar slot the player's perched companion is occupying, or {@code -1} if none is. */
    public static int occupiedSlot(Player player) {
        return OCCUPIED_SLOT.getOrDefault(player.getUUID(), -1);
    }

    @Nullable
    public static Perchable perchedOn(Player player) {
        return ACTIVE.get(player.getUUID());
    }

    private static final Map<UUID, Integer> OCCUPIED_SLOT = new HashMap<>();

    private PerchManager() {}
}
