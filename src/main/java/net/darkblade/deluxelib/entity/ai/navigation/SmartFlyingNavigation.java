package net.darkblade.deluxelib.entity.ai.navigation;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.FlyingPathNavigation;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Extends FlyingPathNavigation with two improvements:
 *  1. Line-of-sight check: if the destination is unobstructed, the vanilla A* still runs
 *     but the {@link #canMoveDirectly} override is used by internal path-validation to allow
 *     more direct routes through open air.
 *  2. Forgiving node advance: the 2-block arrival radius prevents the mob from stalling
 *     when it can't reach the exact path node center.
 */
public class SmartFlyingNavigation extends FlyingPathNavigation {

    public SmartFlyingNavigation(Mob mob, Level level) {
        super(mob, level);
    }

    @Override
    protected boolean canMoveDirectly(Vec3 start, Vec3 end) {
        BlockPos endBlock = BlockPos.containing(end);
        if (this.level.getBlockState(endBlock).isSolid()) {
            return false;
        }
        HitResult hit = this.level.clip(new ClipContext(
                start, end,
                ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,
                this.mob));
        return hit.getType() == HitResult.Type.MISS;
    }

    @Override
    public void tick() {
        super.tick();
        if (this.path != null && !this.path.isDone()) {
            Vec3 next = this.path.getNextEntityPos(this.mob);
            // 4 = 2 blocks squared — more forgiving than the default 1-block check
            if (this.mob.distanceToSqr(next.x, next.y, next.z) < 4.0D) {
                this.path.advance();
            }
        }
    }
}
