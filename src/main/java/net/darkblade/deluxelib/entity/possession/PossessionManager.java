package net.darkblade.deluxelib.entity.possession;

import net.minecraft.world.entity.player.Player;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Server-side registry of active Athena's-Sight-style possessions (player → {@link Possessable}
 * they currently control).
 *
 * <p>The authoritative possession state lives on the {@link Possessable} itself (implementation
 * detail of the concrete entity — a synced controller id plus transient controller/timer fields);
 * this map is a fast reverse lookup so unrelated systems can answer "is this player currently
 * piloting something?" without scanning the level. Used by {@link PossessionEvents} for body
 * invulnerability and by the cancel keybind / input packet to find the entity a player is driving.
 *
 * <p>Only ever touched from the server thread, so a plain {@link HashMap} is safe.
 *
 * <p><b>Lingering entries are a real hazard, not just a crash-only edge case.</b> Entries are put
 * here by the {@link Possessable}'s own start path and are expected to be removed by every one of
 * its end paths ({@link Possessable#stopPossession()}, timer expiry, death, removal from the level)
 * — but nothing in the type system enforces that, and a third-party implementor that misses one
 * path leaves a UUID behind. The consequence is severe and silent: {@link PossessionEvents} zeroes
 * all damage taken by a player in this map, and because the map is {@code static} it outlives the
 * level, so a stale entry grants that player permanent invulnerability for the rest of the JVM's
 * life. Removal via the entity's own {@code remove(RemovalReason)} is <em>not</em> a sufficient
 * safety net either — chunk unload and shutdown route through {@code Entity.setRemoved} (which is
 * {@code public final}) to {@code onRemoval}, never through {@code remove}. {@link PossessionEvents}
 * therefore also clears entries on player logout, on the possessed entity leaving the level, and
 * wholesale when the server stops.
 */
public final class PossessionManager {
    private static final Map<UUID, Possessable> ACTIVE = new HashMap<>();

    /**
     * Records that {@code player} is now piloting {@code possessable}. Idempotent — a plain map
     * {@code put}, so calling it twice for the same session (the implementor's own start path and
     * {@code ActivatePossessionServerPacket}) is harmless.
     */
    public static void begin(Player player, Possessable possessable) {
        ACTIVE.put(player.getUUID(), possessable);
    }

    /** Drops {@code player}'s session, if any. Safe to call when they are not possessing anything. */
    public static void end(Player player) {
        ACTIVE.remove(player.getUUID());
    }

    /**
     * Drops whatever session has {@code possessable} as its target, whoever the controller was.
     * Used by {@link PossessionEvents} when the possessed entity leaves the level, which is the one
     * ending path an implementor cannot reliably hook from the entity itself.
     *
     * @return {@code true} if an entry was actually removed.
     */
    public static boolean endFor(Possessable possessable) {
        return ACTIVE.values().removeIf(active -> active == possessable);
    }

    /** Forgets every session. Called when the server stops, so the static map cannot leak
     * invulnerability into the next world loaded in the same JVM. */
    public static void clear() {
        ACTIVE.clear();
    }

    public static boolean isPossessing(Player player) {
        return ACTIVE.containsKey(player.getUUID());
    }

    private PossessionManager() {}
}
