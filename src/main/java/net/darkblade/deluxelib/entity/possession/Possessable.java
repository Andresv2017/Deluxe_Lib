package net.darkblade.deluxelib.entity.possession;

import net.darkblade.deluxelib.entity.LivingEntityBacked;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * Contract for an entity that a player can pilot directly (camera + movement), Athena's-Sight
 * style: the player's own body stands frozen while they see and act through this entity instead.
 *
 * <p><b>Implementors must also be a {@link LivingEntity}</b>, which is what {@link LivingEntityBacked}
 * states and provides the cast for. This isn't just convention —
 * {@code ActivatePossessionServerPacket} (the one library
 * possession packet that has no entity id to work from, so it must search) looks for the candidate
 * via {@code level.getEntitiesOfClass(LivingEntity.class, area, …)} filtered on {@code instanceof
 * Possessable}; the other two possession packets carry an entity id and resolve it directly. If the
 * contract only required {@link Entity}, that search would have to scan {@code Entity.class}
 * instead — every entity in the area, not just living ones — and degrade accordingly. Restricting
 * the interface to living entities keeps that search cheap without the caller needing to know
 * anything about the concrete implementation.
 *
 * <p><b>Two obligations the compiler cannot enforce.</b> Implementing the methods below is not
 * enough for a working possession; both of these fail <em>silently</em> if you skip them:
 *
 * <ol>
 *   <li><b>Keep {@link PossessionManager} in sync.</b> Call {@link PossessionManager#begin} when a
 *       session starts and {@link PossessionManager#end} on <em>every</em> path that ends one —
 *       explicit cancel, timer expiry, the possessed entity's death, and its removal from the
 *       level. That map is the only thing {@link PossessionEvents} consults to zero incoming damage
 *       on the pilot's frozen body. Miss {@code begin} and the real body stands frozen and fully
 *       vulnerable with no error and no log line; miss one {@code end} path and that player keeps
 *       damage immunity long after the session is over. (The library now also calls {@code begin}
 *       for you from {@code ActivatePossessionServerPacket}, and clears stale entries on logout and
 *       server stop — but those are backstops, not a substitute for ending sessions yourself.)</li>
 *   <li><b>Replicate {@link #getControllerId()} to tracking clients</b> — see that method.</li>
 * </ol>
 *
 * <p>All of this is common-side: {@link PossessionInput} is this library's own record, which
 * exists because 1.20.1's {@code Input} is a client class, so naming it from a common interface
 * would load a client type on a dedicated server. Implementing this carries no dist risk by
 * itself.
 */
public interface Possessable extends LivingEntityBacked {

    /**
     * Entity id of the player currently piloting this entity, or {@code -1} when free (no one is
     * possessing it).
     *
     * <p><b>This value MUST be replicated to tracking clients</b>, not kept in a plain server-side
     * field. The client half of possession reads it <em>every client tick</em>, on every entity
     * being rendered, to decide whether to engage: that is what moves the camera onto this entity,
     * freezes the player body's input and suppresses its clicks. Back it with a server-only
     * {@code int} and the possession will work perfectly server-side while the client never engages
     * at all — no crash, no log line, just a player who is piloting something they cannot see or
     * steer.
     *
     * <p>The mechanism is {@link net.minecraft.network.syncher.SynchedEntityData}: declare an
     * {@code EntityDataAccessor<Integer>} on your entity, define it to {@code -1} in
     * {@code defineSynchedData}, {@code set} it when a session starts and back to {@code -1} when it
     * ends, and return {@code entityData.get(…)} here. Anything else with equivalent
     * server→client replication is fine; a bare field is not.
     */
    int getControllerId();

    /** Server-side: adopt the controller's latest movement intent and look direction. */
    void setControlState(PossessionInput input, float yaw, float pitch);

    /**
     * Server-side: try to start a possession session with {@code player} as the controller.
     * Implementors own every gate that decides whether the attempt succeeds (bonding, cooldowns,
     * safety checks, etc.) — this contract only asks for the outcome.
     *
     * <p><b>On success you must register the session with {@link PossessionManager#begin}</b> (and
     * set the synced controller id — see {@link #getControllerId()}). Without that entry
     * {@link PossessionEvents} has no way to know the player's body should be protected, and it
     * stands frozen and fully vulnerable for the whole session with nothing logged.
     * {@code ActivatePossessionServerPacket} calls {@code begin} too when this method returns
     * {@code true}, so the library covers activations that go through it; calling it yourself is
     * still required for any other entry point (right-click, command, your own packet) and is
     * harmless when both fire — {@code begin} is an idempotent map {@code put}.
     *
     * @return {@code true} if a session actually started.
     */
    boolean tryStartPossession(ServerPlayer player);

    /**
     * Server-side: end the current possession session, if any. Safe to call when nobody is
     * possessing this entity.
     *
     * <p><b>Every ending path must reach {@link PossessionManager#end}</b> for the controlling
     * player — not just this method. Cancel, timer expiry, this entity dying, and this entity being
     * removed from the level are all ending paths, and a path that skips {@code end} leaves that
     * player's UUID in the registry, which means their body takes zero damage indefinitely, in this
     * world and every world after it. The library clears entries on player logout and on server
     * stop, but nothing else can tell that <em>your</em> session ended.
     */
    void stopPossession();

    /** The player this entity is bonded to, or {@code null} if it has no owner. */
    @Nullable
    UUID getOwnerUUID();

    /** True while a player is piloting this entity. */
    default boolean isPossessed() {
        return getControllerId() != -1;
    }

    /**
     * The {@code Possessable} with id {@code entityId} that {@code player} is actually piloting
     * right now, or {@code null} if there is no such entity, it isn't possessable, or someone else
     * (or no one) controls it.
     *
     * <p>Extracted here because the same authorization check — find the entity, confirm it's a
     * {@code Possessable}, confirm the caller is its current controller — used to be copied into
     * every possession packet's {@code executeServer}. Packets outside the library (a consumer's
     * own action packets) can use it too, so authorization isn't something each one reimplements.
     */
    @Nullable
    static Possessable controlledBy(ServerLevel level, ServerPlayer player, int entityId) {
        Entity entity = level.getEntity(entityId);
        if (entity instanceof Possessable possessable && possessable.getControllerId() == player.getId()) {
            return possessable;
        }
        return null;
    }
}
