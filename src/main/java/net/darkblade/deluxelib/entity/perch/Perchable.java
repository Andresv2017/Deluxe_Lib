package net.darkblade.deluxelib.entity.perch;

import net.darkblade.deluxelib.entity.LivingEntityBacked;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

/**
 * Contract for an entity that can ride on a player's raised arm — the falconry "bird on the arm"
 * look. The library's job is to draw it welded to its host and to let the host release it; where it
 * sits, who may perch, and what gesture starts one are the implementor's.
 *
 * <p><b>Implementors must also be a {@link LivingEntity}</b>, which is what {@link LivingEntityBacked}
 * states and provides the cast for. This isn't just convention — {@link #perchedOn} has no entity id
 * to work from (the dismount input deliberately doesn't require aiming at the perched entity), so it
 * must search an area: {@code level.getEntitiesOfClass(LivingEntity.class, …)}. If the contract only
 * required {@link Entity}, that search would have to scan {@code Entity.class} — every entity in the
 * box, not just living ones — and degrade accordingly.
 *
 * <p><b>Starting a perch is deliberately not part of this contract.</b> The library only needs to be
 * able to <em>release</em>. Whether an entity may perch at all, on whom, and after what interaction
 * is content, and stays entirely with the implementor — the same split that left
 * {@code tryStartPossession}'s gates out of {@code Possessable}.
 */
public interface Perchable extends LivingEntityBacked {

    /** How far around the player {@link #perchedOn} looks. A perched entity sits right on its host,
     * so a small box is enough; the slack only covers the tick its real position lags the render by. */
    double SEARCH_RANGE = 4.0;

    /**
     * Entity id of the player this entity is perched on, or {@code -1} when free.
     *
     * <p><b>This value MUST be replicated to tracking clients</b>, not kept in a plain server-side
     * field. The client half of perching reads it every client tick, over every entity being
     * rendered, to build the host→perched map that the render path then consults several times a
     * frame. Back it with a server-only {@code int} and the perch will work perfectly server-side —
     * correct position, correct hitbox — while no client ever draws the entity on an arm or raises
     * that arm: no crash, no log line, just a mechanic that appears not to exist.
     *
     * <p>The mechanism is {@link net.minecraft.network.syncher.SynchedEntityData}: declare an
     * {@code EntityDataAccessor<Integer>}, define it to {@code -1} in {@code defineSynchedData},
     * {@code set} it when perching starts and back to {@code -1} when it ends, and return
     * {@code entityData.get(…)} here.
     */
    int getPerchTargetId();

    /**
     * Server-side: release this entity from {@code player}'s arm, if it should be released.
     *
     * <p>Called by {@code DismountPerchServerPacket}, i.e. driven by a client that asked to dismount.
     * <b>Re-check server-side whatever your perch requires</b> — ownership, that a session isn't in
     * progress, that it is in fact perched on this player — rather than trusting the request. The
     * library has already confirmed one thing only: that this entity reports {@code player} as its
     * perch target.
     */
    void tryStopPerching(ServerPlayer player);

    /**
     * Where this entity sits on its host and how it is drawn there. Called from the render path, so
     * once per frame per perched entity, and also server-side when placing the hitbox — see
     * {@link PerchPlacement} for what the numbers mean and for the tuning caveat.
     *
     * <p>Returning a cached instance is fine and preferred; build a fresh one only if the values can
     * actually change (a live debug tuner being the usual reason).
     */
    PerchPlacement perchPlacement();

    /** True while this entity is perched on someone. */
    default boolean isPerched() {
        return getPerchTargetId() != -1;
    }

    /**
     * Whether this entity should also be drawn welded to its host's own first-person hand.
     *
     * <p>True suits the falconry case this system was built for — the bird sits on the arm you are
     * looking down. Return {@code false} for a perch that is nowhere near the hand (something riding
     * the host's head, shoulder or back): first person is a separate hardcoded transform chain that
     * only ever anchors to the hand, so drawing there would put the creature somewhere it visibly is
     * not in third person. The third-person render is unaffected either way.
     */
    default boolean renderPerchedInFirstPerson() {
        return true;
    }

    /**
     * The {@code Perchable} currently perched on {@code player}, or {@code null} if there is none.
     *
     * <p>Searches by area rather than taking an entity id because the dismount input is
     * "right-click anywhere", by design: a perched entity's hitbox tracks its real position a tick
     * behind the arm-welded render, so requiring a precise click on it would be fiddly. Consumers
     * writing their own perch-related packets can use this too.
     */
    @Nullable
    static Perchable perchedOn(ServerLevel level, ServerPlayer player) {
        AABB area = player.getBoundingBox().inflate(SEARCH_RANGE);
        for (LivingEntity candidate : level.getEntitiesOfClass(LivingEntity.class, area,
                e -> e instanceof Perchable perchable && perchable.getPerchTargetId() == player.getId())) {
            return (Perchable) candidate;
        }
        return null;
    }
}
