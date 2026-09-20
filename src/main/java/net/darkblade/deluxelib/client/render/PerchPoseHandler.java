package net.darkblade.deluxelib.client.render;

import net.minecraft.client.model.HumanoidModel;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.NotNull;

/**
 * Implemented by a <em>perched</em> entity's {@code LivingEntityRenderer} to take full control of how
 * its host is posed while carrying it, in place of the library's default raised right arm.
 * {@code PerchClient} discovers this by checking {@code instanceof} on the perched entity's registered
 * renderer — there is no separate registration step, exactly like {@link RiderPoseHandler}.
 *
 * <p><b>Why this exists alongside {@link RiderPoseHandler}.</b> The two are mirror images and cannot
 * be merged: a rider pose is defined by the <em>vehicle's</em> renderer and applied to its passenger,
 * while a perch pose is defined by the <em>perched entity's</em> renderer and applied to its host. The
 * hook lives on the opposite side of the relationship in each case, so a creature that wants both a
 * two-armed grip and a body lean out of whoever carries it implements this one.
 *
 * <p>Use {@link net.darkblade.deluxelib.client.anim.HumanoidPoseApplier#applyStatic} in the body, the
 * same way a {@code RiderPoseHandler} does — {@code PerchClient} guarantees the un-apply
 * ({@code HumanoidPoseApplier#clearIfNeeded}) happens once the perch ends, so a pose set here never
 * sticks to the shared model.
 *
 * <p>A renderer that does NOT implement this keeps the built-in falconry arm raise, driven by
 * {@code PerchPlacement}'s {@code armXRot}/{@code armYRot}/{@code armZRot} — nothing changes for
 * perchable creatures written before this hook existed.
 */
public interface PerchPoseHandler {

    /**
     * Called after the host's own {@code HumanoidModel#setupAnim} has run, so bone values set here
     * overwrite vanilla's walk/idle pose rather than fight it.
     *
     * @param perched   the entity being carried — the one this renderer draws
     * @param model     the host's humanoid model, shared across every humanoid drawn this frame
     * @param hostState render state of the host being posed
     */
    /**
     * D2: 26.1 hands the host's render state here because its {@code setupAnim} no longer receives
     * the entity. On 1.20.1 the host entity itself is available and is what {@link HumanoidModel} is
     * generic over, so it is passed directly — same position, same role.
     */
    <T extends LivingEntity> void applyHostPose(@NotNull LivingEntity perched,
                                                @NotNull HumanoidModel<T> model,
                                                @NotNull T host);
}
