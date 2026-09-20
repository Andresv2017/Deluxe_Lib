package net.darkblade.deluxelib.entity.possession;

/**
 * A possessing player's movement intent for one tick.
 *
 * <p>This exists because 1.20.1 has no common-side input type. Vanilla's {@code Input} record, which
 * the 26.1 branch uses here, only arrived in 1.21; the 1.20.1 {@code Input} class lives in
 * {@code net.minecraft.client.player} and naming it from a common interface would load a client
 * class on a dedicated server.
 *
 * <p>The components deliberately mirror vanilla's record exactly, in the same order, so moving to a
 * version that has it is a rename and nothing more. {@code sprint} is carried for that reason rather
 * than because anything reads it today.
 *
 * <p>Only {@link #forward()} is currently read by the library's own flight model — the mouse does
 * the steering — but the rest travel so an implementor can use them without a new packet.
 */
public record PossessionInput(
        boolean forward,
        boolean backward,
        boolean left,
        boolean right,
        boolean jump,
        boolean shift,
        boolean sprint
) {
}
