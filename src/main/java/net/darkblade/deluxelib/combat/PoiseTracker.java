package net.darkblade.deluxelib.combat;

/**
 * Server-side poise pool for a single {@link Staggerable} entity. Poise is a depleting resource:
 * incoming hits drain it, and it regenerates back to full after a no-hit grace window. When a hit
 * drains it to zero the entity's guard/stance breaks — {@link #damage} reports that so the caller
 * can trigger the stagger.
 *
 * <p>Config (max, regen delay, regen rate) is read live from the owning {@link Staggerable} so a
 * mob can tune it by overriding those interface methods; the tracker itself holds only runtime
 * state, mirroring how {@link net.darkblade.deluxelib.entity.MovementHysteresis} holds only its
 * own debounce state.
 */
public final class PoiseTracker {

    private final Staggerable owner;

    /** Remaining poise. Lazily seeded to {@link Staggerable#maxPoise()} on first use so an entity
     * that overrides maxPoise in its constructor is respected even though the tracker is a field. */
    private float current;
    private boolean initialized;
    /** Ticks since the last poise hit; drives the regen delay. Starts "long ago" so a mob that is
     * never hit doesn't sit below full. */
    private int ticksSinceHit = Integer.MAX_VALUE;
    /** Explicit poise damage staged by a {@link HitWindow} for the hit it's about to deal, so the
     * {@link PoiseEvents} damage handler uses it instead of the proportional fallback. -1 = none. */
    private float stagedPoise = -1.0F;

    public PoiseTracker(Staggerable owner) {
        this.owner = owner;
    }

    private void ensureInit() {
        if (!this.initialized) {
            this.current = this.owner.maxPoise();
            this.initialized = true;
        }
    }

    /**
     * Drain {@code amount} of poise. Returns {@code true} if this hit broke the pool (reached zero),
     * in which case the pool is refilled to full so it's ready for the next stance after recovery.
     */
    public boolean damage(float amount) {
        this.ensureInit();
        this.ticksSinceHit = 0;
        this.current -= amount;
        if (this.current <= 0.0F) {
            this.current = this.owner.maxPoise();
            return true;
        }
        return false;
    }

    /** Advance one server tick: regenerate toward full once the no-hit grace window has elapsed. */
    public void tick() {
        this.ensureInit();
        if (this.ticksSinceHit < Integer.MAX_VALUE) {
            this.ticksSinceHit++;
        }
        float max = this.owner.maxPoise();
        if (this.ticksSinceHit >= this.owner.poiseRegenDelayTicks() && this.current < max) {
            // Sekiro coupling: worn-down (low-HP) entities recover poise slower, so the stance-break
            // punish gets easier as you grind the mob down. See Staggerable#poiseRegenHealthScale.
            float regen = this.owner.poiseRegenPerTick() * this.owner.poiseRegenHealthScale();
            this.current = Math.min(max, this.current + regen);
        }
    }

    /** Restore to full and clear the hit timer — call when a stagger begins so recovery starts fresh. */
    public void reset() {
        this.ensureInit();
        this.current = this.owner.maxPoise();
        this.ticksSinceHit = Integer.MAX_VALUE;
    }

    // --- Explicit poise staging (hybrid path, see HitWindow.poiseDamage) --------------------------

    /** A {@link HitWindow} stages its explicit poise value right before calling {@code hurt()}; the
     * {@link PoiseEvents} damage handler consumes it during that hurt. */
    public void stagePoise(float amount) {
        this.stagedPoise = amount;
    }

    /** Returns the staged explicit poise (and clears it), or -1 if none was staged. */
    public float consumeStagedPoise() {
        float v = this.stagedPoise;
        this.stagedPoise = -1.0F;
        return v;
    }

    /** Drop any staged value that wasn't consumed (e.g. the hit was blocked/cancelled, so no
     * damage event fired) so it can't leak onto an unrelated later hit. */
    public void clearStagedPoise() {
        this.stagedPoise = -1.0F;
    }

    public float current() {
        this.ensureInit();
        return this.current;
    }

    /** Remaining poise as a 0..1 fraction — handy for a debug overlay or a boss bar. */
    public float fraction() {
        this.ensureInit();
        return this.current / Math.max(0.01F, this.owner.maxPoise());
    }
}
