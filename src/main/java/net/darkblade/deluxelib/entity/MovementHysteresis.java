package net.darkblade.deluxelib.entity;

/**
 * Hold-timer hysteresis for synced ground-movement flags. deltaMovement is not synced for mobs,
 * so idle/walk/run play conditions that read it directly evaluate a different (or stale) value
 * on the client than the server computed, causing the two to disagree and re-trigger the
 * idle/walk crossfade every few ticks. Feed this a server-side "moving now" sample each tick and
 * mirror the result into a synced {@code EntityDataAccessor<Boolean>} so client and server agree.
 *
 * <p>Same pattern as {@link AbstractFlyingEntity#isGroundMoving()}, extracted so
 * {@link GuardingMeleeEntity} and {@link CortexMonster} don't each reimplement the hold-timer math.
 */
public final class MovementHysteresis {

    private static final int HOLD_TICKS = 6;

    private int holdTicks;

    /** Call once per server tick with whether the entity is moving right now. Returns the
     * (possibly held-over) synced value to write. */
    public boolean tick(boolean movingNow) {
        if (movingNow) {
            this.holdTicks = HOLD_TICKS;
            return true;
        }
        if (this.holdTicks > 0) {
            this.holdTicks--;
            return true;
        }
        return false;
    }
}
