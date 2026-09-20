package net.darkblade.deluxelib.entity;

import net.darkblade.deluxelib.anim.Animatable;
import net.darkblade.deluxelib.entity.ai.cortex.Cortex;
import net.darkblade.deluxelib.entity.ai.cortex.CortexState;
import net.darkblade.deluxelib.entity.ai.cortex.goal.CortexGoal;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Base class for hostile mobs driven by an {@link Cortex} FSM.
 *
 * <p>Handles all the wiring that every cortex-driven entity would otherwise repeat:</p>
 * <ul>
 *   <li>Builds the cortex and installs it as a {@link CortexGoal} (priority 1,
 *       behind a {@link FloatGoal} at 0). Extra goals go in {@link #registerExtraGoals()}.</li>
 *   <li>Syncs the current state id to the client every tick ({@link #syncedState()}).</li>
 *   <li>Forwards {@code hurt}, {@code die}, {@code setTarget} and effect events to the FSM.</li>
 * </ul>
 *
 * <p>Note that goals are only registered server-side, so {@link #getCortex()} is
 * {@code null} on the client; use {@link #syncedState()} there.</p>
 *
 * @param <E> the concrete entity type (self-referential)
 * @param <S> state enum type
 */
public abstract class CortexMonster<E extends CortexMonster<E, S>, S extends Enum<S> & CortexState> extends PathfinderMob implements Enemy {

    private static final EntityDataAccessor<Integer> CURRENT_STATE =
            SynchedEntityData.defineId(CortexMonster.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> DATA_IS_MOVING =
            SynchedEntityData.defineId(CortexMonster.class, EntityDataSerializers.BOOLEAN);

    @Nullable
    private Cortex<E, S> cortex;

    private S[] stateValues;

    private final MovementHysteresis movementHysteresis = new MovementHysteresis();

    /** Desplazamiento horizontal al cuadrado por encima del cual se considera que se mueve. */
    private static final double MOVE_EPSILON_SQR = 2.5E-7;

    protected CortexMonster(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
    }

    /** Not a vanilla Monster subclass: without this, Mob#shouldDropExperience defaults to false
     *  and these mobs would drop no XP. Override to change per-mob. */
    @Override
    public boolean shouldDropExperience() {
        return true;
    }

    /**
     * Builds this entity's FSM. Called once during construction (from {@code registerGoals}),
     * so it must not rely on subclass fields being initialized.
     */
    protected abstract Cortex<E, S> buildCortex();

    /**
     * Initial/fallback state. Must return a constant; called during construction.
     */
    protected abstract S defaultState();

    /**
     * Hook for additional vanilla goals. The cortex's {@link CortexGoal}
     * monopolizes MOVE/LOOK at priority 1, so extra goals should not compete for those flags.
     */
    protected void registerExtraGoals() {
        ;;
    }

    @SuppressWarnings("unchecked")
    protected final E typedSelf() {
        return (E) this;
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));

        this.cortex = buildCortex();
        this.goalSelector.addGoal(1, new CortexGoal<>(typedSelf(), this.cortex));

        registerExtraGoals();
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.getEntityData().define(CURRENT_STATE, defaultState().id());
        this.getEntityData().define(DATA_IS_MOVING, false);
    }

    @Override
    public void tick() {
        super.tick();
        if (!level().isClientSide) {
            if (this.cortex != null) {
                this.getEntityData().set(CURRENT_STATE, this.cortex.activeStateId());
            }
            boolean moving = this.movementHysteresis.tick(this, MOVE_EPSILON_SQR);
            if (moving != this.getEntityData().get(DATA_IS_MOVING)) {
                this.getEntityData().set(DATA_IS_MOVING, moving);
            }
        }
    }

    /**
     * True while moving on the ground, with hysteresis (see {@link MovementHysteresis}).
     * Use in idle/walk/run play conditions instead of checking deltaMovement directly — deltaMovement
     * isn't reliably synced to the client for mobs, so a raw check evaluates differently on each
     * side and flickers between idle/walk every few ticks.
     */
    public boolean isMoving() { return this.getEntityData().get(DATA_IS_MOVING); }

    /**
     * Current server-side state (source of truth for play conditions and behaviors)
     */
    public S serverState() {
        if (this.cortex == null) {
            return defaultState();
        }
        final S state = this.cortex.activeState();
        return state != null ? state : defaultState();
    }

    /**
     * Synced state, readable client-side (renderer, debug)
     */
    public S syncedState() {
        final int id = this.getEntityData().get(CURRENT_STATE);
        for (final S state : stateValues()) {
            if (state.id() == id) {
                return state;
            }
        }
        return defaultState();
    }

    private S[] stateValues() {
        if (this.stateValues == null) {
            this.stateValues = defaultState().getDeclaringClass().getEnumConstants();
        }
        return this.stateValues;
    }

    /**
     * The FSM instance, or {@code null} on the client (goals are server-only)
     */
    @Nullable
    public Cortex<E, S> getCortex() {
        return this.cortex;
    }

    @Override
    public boolean hurt(@NotNull DamageSource source, float amount) {
        final boolean wasHurt = super.hurt(source, amount);

        if (wasHurt && !level().isClientSide && this.cortex != null) {
            this.cortex.signalDamage(typedSelf(), source, amount);
        }

        return wasHurt;
    }

    @Override
    public void die(@NotNull DamageSource damageSource) {
        if (!level().isClientSide && this.cortex != null) {
            this.cortex.signalDeath(typedSelf());
        }
        super.die(damageSource);
    }

    /** Corpse lingers until the death variant registered via {@code MobAnimator#registerDeath}
     * finishes (vanilla removes at 20 ticks). CortexMonster itself doesn't require Animatable,
     * so non-animated subclasses fall through to vanilla behavior. */
    @Override
    protected void tickDeath() {
        if (this instanceof Animatable<?> animatable) {
            animatable.animator().tickDeath();
        } else {
            super.tickDeath();
        }
    }

    @Override
    public void setTarget(@Nullable LivingEntity target) {
        final LivingEntity previous = getTarget();
        super.setTarget(target);

        if (!level().isClientSide && this.cortex != null) {
            this.cortex.signalTargetChange(typedSelf(), previous, target);
        }
    }

    @Override
    protected void onEffectAdded(@NotNull MobEffectInstance effectInstance, @Nullable Entity source) {
        super.onEffectAdded(effectInstance, source);

        if (!level().isClientSide && this.cortex != null) {
            this.cortex.signalEffect(typedSelf(), effectInstance);
        }
    }

}
