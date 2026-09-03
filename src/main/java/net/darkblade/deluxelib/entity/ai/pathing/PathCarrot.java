package net.darkblade.deluxelib.entity.ai.pathing;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * String-pulled lookahead steer point ("carrot on a stick") over the mob's current navigation
 * path. A* returns block-centre nodes, so even a visually straight route is a staircase of small
 * lateral kinks — steering at the raw next node turns each kink into a visible course correction,
 * and steering at the target instead needs a stack of arbitration heuristics that themselves
 * oscillate (the historical zigzag). This class replaces both with one continuous steer point:
 *
 * <ol>
 *   <li><b>String pulling</b> — the path's next-node index is advanced past every node the mob
 *       can reach in a straight walkable line, collapsing a staircase of nodes into its longest
 *       direct segment. Advancing the index (rather than merely aiming past the nodes) keeps
 *       {@code PathNavigation}'s node-acceptance and stuck-detection logic in agreement with
 *       where the mob is actually heading.</li>
 *   <li><b>Lookahead</b> — the steer point is the position a fixed arc distance ahead of the mob
 *       along the remaining polyline. It slides continuously as the mob advances — never a step
 *       change — so a rate-limited turn controller chasing it always draws a clean arc. When the
 *       remaining path is shorter than the lookahead, the carrot rests on the path's endpoint —
 *       the one place pure pursuit does need help, since a carrot the mob can reach is a carrot
 *       the mob can overshoot. See {@link #advancePastPassedNodes}.</li>
 * </ol>
 *
 * <p>When the target is directly reachable, string pulling collapses the path to a single
 * segment and the carrot converges on the endpoint by itself — direct pursuit "for free",
 * with no line-of-sight steering mode to switch in and out of.</p>
 *
 * <p>The walkability scan is deliberately conservative (flat same-Y line, sturdy ground, no
 * fluids/fire, full-height clearance): a rejected shortcut merely falls back to following the
 * A* nodes, which is always correct.</p>
 */
public final class PathCarrot {

    /** Spacing of walkability samples along a candidate shortcut segment. */
    private static final double SAMPLE_STEP = 0.5;
    /** How often (ticks) the forward walkability scan reruns; between scans the carrot just
     *  slides along the already-pulled polyline, which is cheap. */
    private static final int PULL_RESCAN_TICKS = 4;
    /** Horizontal cap on how far ahead string pulling scans. Beyond this the carrot can't reach
     *  the node this pass anyway, so walkability checks there are wasted work. */
    private static final double PULL_MAX_DISTANCE = 12.0;
    /** Floor on the radius inside which a point counts as merely walked-past rather than a
     *  genuine destination behind the mob (see {@link #hasPassed}). Sized like vanilla's own
     *  node-acceptance radius, so nothing is retired that navigation was still steering at. */
    private static final double PASSED_RADIUS_MIN = 0.75;
    /** Ticks of travel added to the passed radius: the overshoot that puts a point behind the mob
     *  is exactly the ground it covers between two acceptance tests. */
    private static final double PASSED_RADIUS_TICKS = 2.0;

    private Path lastPath;
    private int lastScanTick = Integer.MIN_VALUE;

    /**
     * The point the mob should steer at this tick, {@code lookahead} blocks ahead of it along
     * its (string-pulled) navigation path — or {@code null} when there is no live path, in which
     * case the caller should fall back to the move control's wanted position.
     */
    public @Nullable Vec3 steerPoint(@NotNull Mob mob, double lookahead) {
        Path path = mob.getNavigation().getPath();
        if (path == null || path.isDone()) {
            this.lastPath = null;
            return null;
        }
        advancePastPassedNodes(mob, path);
        if (path.isDone()) {
            this.lastPath = null;
            return null; // every node walked past — the leg is finished, not merely overshot
        }
        if (path != this.lastPath || mob.tickCount - this.lastScanTick >= PULL_RESCAN_TICKS) {
            this.lastPath = path;
            this.lastScanTick = mob.tickCount;
            stringPull(mob, path);
        }
        return carrotAlong(mob, path, lookahead);
    }

    /** True when a point at horizontal offset ({@code dx}, {@code dz}) from the mob has been
     *  walked PAST: the mob is moving, the point is within a stride's reach, and it lies behind
     *  the direction of travel.
     *
     *  <p>All three conditions carry weight. Distance is what separates an overshoot from a
     *  destination that legitimately sits at the mob's back — the latter must be turned toward,
     *  not discarded. Movement is what makes the test safe: a mob can only rebase a point by
     *  travelling over it, so a stationary mob never retires anything, and this can never become
     *  the stall that an arrival radius by distance alone produces. And "behind" is measured
     *  against velocity rather than yaw, because velocity is what did the overshooting. */
    public static boolean hasPassed(@NotNull Mob mob, double dx, double dz) {
        Vec3 velocity = mob.getDeltaMovement();
        double speed = velocity.horizontalDistance();
        if (speed < 1.0E-3) {
            return false;
        }
        double radius = Math.max(PASSED_RADIUS_MIN,
                mob.getBbWidth() * 0.5 + speed * PASSED_RADIUS_TICKS);
        if (dx * dx + dz * dz > radius * radius) {
            return false;
        }
        return dx * velocity.x + dz * velocity.z < 0.0;
    }

    /** Retires leading nodes the mob has already walked over.
     *
     *  <p>Pure pursuit is only defined for a carrot AHEAD of the mob. A node that has been
     *  stepped past still yields a perfectly well-formed bearing — pointing backwards — so
     *  steering at it turns the mob around, and at a capped turn rate that reads as a full spin
     *  on the spot at the end of every leg. Worse, the mob then walks a circle to reach a point
     *  it is standing on, and the bearing rotates with it, so the spin overshoots 180°.
     *
     *  <p>Vanilla node acceptance has the same blind spot: it advances a node the mob is NEAR,
     *  which says nothing about a node it has cleared. Advancing the index here (rather than just
     *  aiming past it) keeps {@code PathNavigation} in agreement, exactly as string pulling does;
     *  retiring the last node leaves the path done, which is how the leg closes out. */
    private static void advancePastPassedNodes(Mob mob, Path path) {
        int first = path.getNextNodeIndex();
        int index = first;
        while (index < path.getNodeCount()) {
            Vec3 node = path.getEntityPosAtNode(mob, index);
            if (!hasPassed(mob, node.x - mob.getX(), node.z - mob.getZ())) {
                break;
            }
            index++;
        }
        if (index > first) {
            path.setNextNodeIndex(index);
        }
    }

    /** Advances {@code path}'s next-node index to the furthest node reachable from the mob's
     *  position in a straight walkable line. Only flat runs are pulled (every skipped node on
     *  the same Y): across a step the node sequence is followed as-is, which is always safe. */
    private static void stringPull(Mob mob, Path path) {
        int first = path.getNextNodeIndex();
        if (first + 1 >= path.getNodeCount()) {
            return;
        }
        int refY = path.getNode(first).y;
        if (Math.abs(mob.getY() - refY) > 1.0) {
            return; // mid-step / airborne — don't shortcut until back on the path's level
        }
        Vec3 from = mob.position();
        int pulled = first;
        for (int i = first + 1; i < path.getNodeCount(); i++) {
            if (path.getNode(i).y != refY) {
                break;
            }
            Vec3 nodePos = path.getEntityPosAtNode(mob, i);
            if (horizontalDistSqr(from, nodePos) > PULL_MAX_DISTANCE * PULL_MAX_DISTANCE) {
                break;
            }
            if (!directlyWalkable(mob, from, nodePos, refY)) {
                break;
            }
            pulled = i;
        }
        if (pulled > first) {
            path.setNextNodeIndex(pulled);
        }
    }

    /** The position {@code lookahead} blocks of arc length ahead of the mob along the remaining
     *  path polyline (mob → next node → … → end), interpolated within a segment so it slides
     *  continuously. Clamps to the path endpoint when the remaining path is shorter. */
    private static Vec3 carrotAlong(Mob mob, Path path, double lookahead) {
        Vec3 prev = mob.position();
        double remaining = lookahead;
        for (int i = path.getNextNodeIndex(); i < path.getNodeCount(); i++) {
            Vec3 node = path.getEntityPosAtNode(mob, i);
            double seg = Math.sqrt(horizontalDistSqr(prev, node));
            if (seg >= remaining && seg > 1.0E-4) {
                double t = remaining / seg;
                return new Vec3(prev.x + (node.x - prev.x) * t, node.y, prev.z + (node.z - prev.z) * t);
            }
            remaining -= seg;
            prev = node;
        }
        return prev;
    }

    /** Conservative straight-line walkability from {@code from} to {@code to} at foot level
     *  {@code feetY}: every {@link #SAMPLE_STEP} blocks the mob's (slightly slimmed) collision
     *  box must fit, the ground below must have a sturdy top face, and neither feet nor ground
     *  may hold fluid or fire. A* already vetted the nodes themselves — this vets the straight
     *  line between them (which may cross pits, fences, or lava pools the path went around). */
    private static boolean directlyWalkable(Mob mob, Vec3 from, Vec3 to, int feetY) {
        Level level = mob.level();
        double dx = to.x - from.x;
        double dz = to.z - from.z;
        double dist = Math.sqrt(dx * dx + dz * dz);
        if (dist < SAMPLE_STEP) {
            return true;
        }
        int samples = (int) Math.ceil(dist / SAMPLE_STEP);
        // Slimmer than the real hitbox so a wall the path legitimately brushes doesn't veto the
        // shortcut; clearance errors that small are absorbed by normal collision resolution.
        float halfWidth = mob.getBbWidth() * 0.45F;
        for (int k = 1; k <= samples; k++) {
            double t = (double) k / samples;
            double x = from.x + dx * t;
            double z = from.z + dz * t;
            AABB box = new AABB(x - halfWidth, feetY + 0.1, z - halfWidth,
                    x + halfWidth, feetY + mob.getBbHeight() - 0.1, z + halfWidth);
            if (!level.noCollision(mob, box)) {
                return false;
            }
            BlockPos feet = BlockPos.containing(x, feetY, z);
            BlockState feetState = level.getBlockState(feet);
            if (!feetState.getFluidState().isEmpty() || feetState.is(BlockTags.FIRE)) {
                return false;
            }
            BlockPos groundPos = feet.below();
            BlockState ground = level.getBlockState(groundPos);
            if (!ground.getFluidState().isEmpty() || !ground.isFaceSturdy(level, groundPos, Direction.UP)) {
                return false;
            }
        }
        return true;
    }

    private static double horizontalDistSqr(Vec3 a, Vec3 b) {
        double dx = b.x - a.x;
        double dz = b.z - a.z;
        return dx * dx + dz * dz;
    }
}
