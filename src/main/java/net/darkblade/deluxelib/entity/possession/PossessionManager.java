package net.darkblade.deluxelib.entity.possession;

import net.darkblade.deluxelib.test.ArpyEntity;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Server-side registry of active possessions (player → arpy they currently pilot).
 *
 * <p>The authoritative possession state lives on the {@link ArpyEntity} itself (a synced
 * {@code CONTROLLER_ID} plus transient controller/timer fields); this map is a fast reverse lookup
 * so unrelated systems can answer "is this player currently piloting an arpy?" without scanning the
 * level. Used by {@link PossessionEvents} to keep the frozen body invulnerable.
 *
 * <p>Only ever touched from the server thread, so a plain {@link HashMap} is safe. Entries are
 * added in {@code ArpyEntity#startPossession} and removed in {@code ArpyEntity#stopPossession}
 * (and on death/removal), so a lingering entry can only survive a hard crash, never normal play.
 */
public final class PossessionManager {
    private static final Map<UUID, ArpyEntity> ACTIVE = new HashMap<>();

    public static void begin(Player player, ArpyEntity arpy) {
        ACTIVE.put(player.getUUID(), arpy);
    }

    public static void end(Player player) {
        ACTIVE.remove(player.getUUID());
    }

    public static boolean isPossessing(Player player) {
        return ACTIVE.containsKey(player.getUUID());
    }

    @Nullable
    public static ArpyEntity getArpy(Player player) {
        return ACTIVE.get(player.getUUID());
    }

    private PossessionManager() {}
}
