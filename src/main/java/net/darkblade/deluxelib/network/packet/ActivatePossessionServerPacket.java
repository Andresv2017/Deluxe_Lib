package net.darkblade.deluxelib.network.packet;

import net.darkblade.deluxelib.entity.possession.Possessable;
import net.darkblade.deluxelib.entity.possession.PossessionManager;
import net.darkblade.deluxelib.network.AbstractNetworkPacket;
import net.darkblade.deluxelib.network.ExtendedFriendlyByteBuf;
import net.darkblade.deluxelib.network.PacketSide;
import net.darkblade.deluxelib.network.ServerPacketContext;
import net.darkblade.deluxelib.network.Side;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.NotNull;

import java.util.Comparator;
import java.util.List;

/**
 * Client → server: the player pressed the Athena's Sight activation keybind. No entity id is sent —
 * unlike right-clicking a specific entity, invoking a bonded companion with a key just means "mine,"
 * so the server finds the nearest {@link Possessable} actually bonded to this player (see
 * {@link Possessable#getOwnerUUID}) within range and asks it to start a possession session (which
 * re-validates every other gate itself — the concrete entity owns those; see
 * {@link Possessable#tryStartPossession}).
 *
 * <p>Candidates are walked nearest-first and the first one that <em>accepts</em> wins: a refusal
 * (cooldown, the implementor's own gates) falls through to the next-nearest rather than failing the
 * whole activation. Entities already being possessed are skipped outright
 * ({@link Possessable#isPossessed()}).
 *
 * <p><b>Known limitation — no way to disambiguate between mods.</b> This packet carries no payload,
 * so the search matches <i>any</i> {@link Possessable} bonded to the sender. With a single consumer
 * that is exactly right; with two mods each shipping their own bonded companion, whichever happens
 * to be closer wins, and {@code PossessionClient.requestActivate()} has no way to say which one it
 * meant. The clean fix is an entity-type filter on the packet, deliberately deferred: adding that
 * field later breaks nobody, whereas guessing its shape now — before a second real consumer exists
 * to say what it needs — bakes in an API that may well be wrong.
 */
@PacketSide(side = Side.SERVER)
public final class ActivatePossessionServerPacket extends AbstractNetworkPacket<ActivatePossessionServerPacket> {
    /** How far to search for the player's bonded companion. */
    private static final double SEARCH_RANGE = 32.0;

    @Override
    protected void read(@NotNull ExtendedFriendlyByteBuf buf) {
    }

    @Override
    protected void write(@NotNull ExtendedFriendlyByteBuf buf) {
    }

    @Override
    protected void executeServer(@NotNull ServerPacketContext context) {
        ServerLevel level = context.level;
        ServerPlayer player = context.player;
        if (level == null || player == null) {
            return;
        }
        AABB area = player.getBoundingBox().inflate(SEARCH_RANGE);
        // Already-possessed candidates are excluded here rather than left for tryStartPossession to
        // refuse: a busy companion should never consume the activation from a free one behind it.
        List<LivingEntity> candidates = level.getEntitiesOfClass(LivingEntity.class, area,
                e -> e.isAlive() && e instanceof Possessable possessable
                        && !possessable.isPossessed()
                        && player.getUUID().equals(possessable.getOwnerUUID()));
        candidates.sort(Comparator.comparingDouble(e -> e.distanceToSqr(player)));
        for (LivingEntity candidate : candidates) {
            Possessable possessable = (Possessable) candidate;
            if (possessable.tryStartPossession(player)) {
                // The implementor is required to register the session itself (see Possessable), but
                // nothing can enforce that, and a missing entry means the pilot's frozen body takes
                // full damage for the whole session. begin() is a plain map put, so doing it here
                // too is idempotent — the double call when the implementor is correct is a no-op.
                PossessionManager.begin(player, possessable);
                return;   // first candidate that accepts wins; a refusal falls through to the next
            }
        }
    }

    public ActivatePossessionServerPacket() {}
}
