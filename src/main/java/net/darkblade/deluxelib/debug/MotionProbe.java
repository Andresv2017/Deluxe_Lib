package net.darkblade.deluxelib.debug;

import net.minecraft.world.entity.Mob;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Opt-in instrumentation tap for the locomotion controllers. Nothing is installed by default:
 * {@link #sink(Sink)} is null until a consumer (a debug command, a test harness) installs one,
 * and every call site is gated behind {@link #active()}, so a production build pays one volatile
 * read per controller tick and allocates nothing.
 *
 * <p>Two samples are emitted per mob per tick, in the order the game runs them:
 * <ol>
 *   <li>{@link Steer} — from {@code DirectionalMoveControl.tick()}, inside {@code serverAiStep},
 *       i.e. BEFORE {@code travel()} applies this tick's acceleration. It reports what the
 *       controller decided: where it steered, how far the yaw moved, what speed it asked for.</li>
 *   <li>{@link Body} — from the body rotation control, inside {@code tickHeadTurn}, i.e. AFTER
 *       {@code travel()} and {@code move()}. At that point the tick's real displacement
 *       ({@code getX() - xo}) is final, so a consumer can compare the rendered body yaw against
 *       the direction the mob actually travelled — the drift measurement.</li>
 * </ol>
 */
public final class MotionProbe {
    private MotionProbe() {}

    private static volatile Sink sink;

    public interface Sink {
        void steer(@NotNull Mob mob, @NotNull Steer sample);

        void body(@NotNull Mob mob, @NotNull Body sample);
    }

    /**
     * One tick of {@code DirectionalMoveControl}.
     *
     * @param phase        which branch ran: MOVE_TO, ARRIVED, STRAFE, or the idle operation name
     * @param snapped      true when this tick fired the "fresh move order" yRot ← yBodyRot reset
     * @param steerSource  LOCK (combat face-lock), CARROT (path lookahead), WANTED (raw waypoint),
     *                     ALIGNED (horizontally on the waypoint), STRAFE_FACING, or NONE
     * @param yRotBefore   body yaw at entry, after any snap
     * @param targetYaw    yaw the controller wanted this tick (NaN when it did not steer)
     * @param error        wrapped targetYaw - yRotBefore
     * @param minTurn      anti-orbit adaptive floor on the turn step
     * @param maxTurn      effective cap on the turn step
     * @param yRotAfter    body yaw after the turn step
     * @param curvature    speed scale applied by the speed-turn coupling
     * @param speedSet     value handed to {@code Mob.setSpeed} (drives zza, and accel scales with
     *                     its SQUARE once friction cancels out on normal ground)
     * @param velX         pre-travel horizontal velocity, i.e. last tick's residual momentum
     */
    public record Steer(@NotNull String phase,
                        boolean snapped,
                        double speedModifier,
                        double wantedX, double wantedY, double wantedZ,
                        @NotNull String steerSource,
                        double steerX, double steerZ, double steerDist,
                        float yRotBefore, float targetYaw, float error,
                        float minTurn, float maxTurn, float yRotAfter,
                        float curvature, float speedSet,
                        double velX, double velZ,
                        boolean navDone) {}

    /**
     * One tick of the body rotation control.
     *
     * @param branch     MOVING (body follows yRot), STILL (body follows yHeadRot), STEERING
     *                   (Wild Bond's fork: yaw is turning even though displacement is below the
     *                   travel threshold), or RIDDEN
     * @param target     the angle the body was told to follow this tick
     * @param targetVel  that angle's own per-tick velocity, used for the catch-up cap
     * @param diff       remaining gap after the direction-continuity correction
     * @param travelSqr  dx*dx + dz*dz for this tick — what the moving/still test reads
     */
    public record Body(@NotNull String branch,
                       float yRot, float yRotO,
                       float yBodyRotBefore, float yBodyRotAfter,
                       float target, float targetVel,
                       float diff, float factor, float maxStep,
                       float yHeadRot, float yHeadRotO,
                       double travelSqr) {}

    public static void sink(@Nullable Sink installed) {
        sink = installed;
    }

    public static boolean active() {
        return sink != null;
    }

    public static void steer(@NotNull Mob mob, @NotNull Steer sample) {
        Sink installed = sink;
        if (installed != null) {
            installed.steer(mob, sample);
        }
    }

    public static void body(@NotNull Mob mob, @NotNull Body sample) {
        Sink installed = sink;
        if (installed != null) {
            installed.body(mob, sample);
        }
    }
}
