package net.darkblade.deluxelib.client.render;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A passenger handled by {@link RiderPoseHandler} is rendered exactly once, manually, from
 * inside {@link RiderPassengerLayer}. That manual call re-enters the same vanilla render path
 * that also drives the dispatcher's normal per-entity render pass for that same passenger, so
 * something has to tell the two apart or the rider gets drawn twice (once at the vehicle-relative
 * transform, once at its default standalone position).
 *
 * <p>The layer marks a passenger's UUID immediately before its manual render call; whichever
 * render attempt for that UUID happens next consumes the mark and is allowed through, and any
 * other attempt that finds no mark is the dispatcher's independent pass and gets cancelled. This
 * works regardless of whether the vehicle or the passenger happens to be processed first in a
 * given frame.
 */
@OnlyIn(Dist.CLIENT)
final class RiderRenderState {
    private static final Set<UUID> PENDING = ConcurrentHashMap.newKeySet();

    static void markPending(UUID passengerId) {
        PENDING.add(passengerId);
    }

    static boolean consumePending(UUID passengerId) {
        return PENDING.remove(passengerId);
    }

    private RiderRenderState() {}
}
