package net.darkblade.deluxelib.anim;

import org.jetbrains.annotations.NotNull;

/**
 * Evaluated on both client and server. Safe to read entity state that's actually networked
 * (synced flags like {@code isAggressive()}, position/motion, etc.) — client and server agree
 * on those. Do NOT read server-only state, like a custom {@link net.minecraft.world.entity.ai.goal.Goal}'s
 * internal fields, that's never updated on the client's copy of that goal: the client would
 * permanently see a stale value, mismatching the server's. {@link BaseAnimation#tick(int)} already
 * stops the client from acting on that mismatch (it never self-interrupts; it only obeys the
 * server's start/stop sync packets) — but the result is just that the client's evaluation of
 * this condition is meaningless, not wrong-but-harmless, so don't rely on it being accurate there.
 */
@FunctionalInterface
public interface IPlayCondition {
    boolean canPlay(@NotNull BaseAnimation anim);
}
