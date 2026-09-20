package net.darkblade.deluxelib.entity.perch;

/**
 * Where a {@link Perchable} sits on its host, and how it is drawn there. Everything that is
 * per-creature tuning rather than mechanism, in one value.
 *
 * <p><b>Common, not client-only, on purpose.</b> {@link #side()}/{@link #height()}/{@link #forward()}
 * are needed on both sides — the client draws the perched entity there, and the server puts its
 * hitbox there — and before this record existed those three numbers lived as two separate sets of
 * constants that had to be kept equal by hand. Tuning one and forgetting the other desynced what you
 * saw from what you could touch, with no error and nothing logged. One value, read by both sides,
 * makes that impossible.
 *
 * <p>The three groups are unrelated coordinate spaces and do <em>not</em> convert into one another:
 *
 * <ul>
 *   <li><b>{@code side}/{@code height}/{@code forward}</b> — offset from the host in blocks, in world
 *       axes: out to the host's right, up from their feet, ahead of their shoulder line.</li>
 *   <li><b>{@code armXRot}/{@code armYRot}/{@code armZRot}</b> — radians applied straight to the
 *       host's right arm bone. Sign is counter-intuitive: for the right arm a NEGATIVE {@code zRot}
 *       folds it in across the chest, so opening it outward needs a positive value, and it has to
 *       pass ~1.571 (90°) to rise above horizontal.</li>
 *   <li><b>{@code fp*}</b> — first person only. Vanilla's first-person hand is a completely separate
 *       hardcoded transform chain in {@code ItemInHandRenderer} that never runs
 *       {@code HumanoidModel#setupAnim}, so these numbers have no relationship at all to the two
 *       groups above and need their own tuning pass.</li>
 * </ul>
 *
 * <p>{@code modelScale} is the perched entity's own model scale in third person (the renderer's own
 * shrink never runs on this path, because drawing the entity inside its host's pass skips
 * {@code setupRotations}); {@code fpScale} multiplies it in first person, which sits much closer to
 * the camera.
 *
 * <p><b>A live tuner moves the visual, not the hitbox.</b> An implementor may return values that a
 * client-side debug tuner is currently overriding — that is the intended way to dial these in. But
 * the server computes the hitbox position from its own call to
 * {@link Perchable#perchPlacement()}, which never sees a client's overrides, so while tuning, the
 * drawn position and the real position drift apart until the values are pasted back into the
 * compiled constants. That is expected for a debug tool, not a bug.
 */
public record PerchPlacement(
        float side, float height, float forward,
        float armXRot, float armYRot, float armZRot,
        float fpX, float fpY, float fpZ,
        float fpXRot, float fpYRot, float fpZRot,
        float modelScale, float fpScale) {
}
