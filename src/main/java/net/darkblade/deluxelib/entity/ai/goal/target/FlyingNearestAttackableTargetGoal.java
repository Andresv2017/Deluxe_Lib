package net.darkblade.deluxelib.entity.ai.goal.target;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.NotNull;

import java.util.function.Predicate;

/**
 * {@link NearestAttackableTargetGoal} with a configurable vertical search range. Vanilla's
 * {@code TargetGoal.getTargetSearchArea} inflates the search box by the horizontal follow range
 * on X/Z but only a hardcoded ±4 blocks on Y — fine for ground mobs, but a flying creature
 * cruising 10+ blocks above the terrain simply can't see ground-based prey at all, no matter how
 * large {@code Attributes.FOLLOW_RANGE} is set. This overrides just that vertical slice.
 */
public class FlyingNearestAttackableTargetGoal<T extends LivingEntity> extends NearestAttackableTargetGoal<T> {

    private final double verticalRange;

    /** @param verticalRange half-height of the search box on Y — size it to the mob's actual
     *                       flight ceiling above terrain, plus a margin for terrain undulation. */
    public FlyingNearestAttackableTargetGoal(@NotNull Mob mob, @NotNull Class<T> targetType,
                                             boolean mustSee, double verticalRange) {
        super(mob, targetType, mustSee);
        this.verticalRange = verticalRange;
    }

    /** Same, keeping only targets that pass {@code condition}. It is asked on every search, so a config
     * switch behind it takes effect at once. */
    public FlyingNearestAttackableTargetGoal(@NotNull Mob mob, @NotNull Class<T> targetType, boolean mustSee,
                                             double verticalRange, @NotNull Predicate<LivingEntity> condition) {
        super(mob, targetType, 10, mustSee, false, condition);
        this.verticalRange = verticalRange;
    }

    @Override
    protected @NotNull AABB getTargetSearchArea(double targetDistance) {
        return this.mob.getBoundingBox().inflate(targetDistance, this.verticalRange, targetDistance);
    }
}
