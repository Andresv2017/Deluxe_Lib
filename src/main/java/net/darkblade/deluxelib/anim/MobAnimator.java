package net.darkblade.deluxelib.anim;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;
import lombok.experimental.NonFinal;
import lombok.experimental.UtilityClass;
import lombok.extern.slf4j.Slf4j;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.darkblade.deluxelib.DeluxeLib;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.function.BiConsumer;

@Slf4j
@Getter
@FieldDefaults(level = AccessLevel.PUBLIC, makeFinal = true)
@RequiredArgsConstructor
public class MobAnimator<T extends LivingEntity> {
    /** Per-animation START/STOP/BLEND logging. Off by default — it logs several lines per entity
     * per tick, which is unusable with more than a handful of mobs on screen. Turn it on for a run
     * with {@code -Ddeluxelib.animDebug=true}. */
    public static final boolean DEBUG = Boolean.getBoolean("deluxelib.animDebug");
    public static final AnimSource EMPTY_SOURCE = new AnimSource(() -> null) {
        @Contract(pure = true)
        @Override
        public void start(int tickCount) {
        }

        @Contract(pure = true)
        @Override
        public void stop() {
        }
    };
    public static final BaseAnimation EMPTY = NullAnimation.INSTANCE;
    T entity;
    Map<Integer, BlendLayer> layers = new LinkedHashMap<>();
    Map<String, Object> walkRegistry = new LinkedHashMap<>();
    @NonFinal
    @Getter
    String currentWalkName = null;
    @NonFinal
    @Getter
    float walkSpeedModifier = 1.0F;
    @NonFinal
    @Setter
    BiConsumer<T, MobAnimator<T>> walkSelector = (entity, animator) -> {};
    /** Absolute tick until which a trailing invulnerability window (from an animation that has
     * already stopped) keeps this entity immune. See {@link #isInvulnerable()}. */
    @NonFinal
    @Getter
    int invulnerableUntilTick = 0;
    /** Names of the death variants registered via {@link #registerDeath}; one is picked at random
     * when the entity dies. */
    List<String> deathAnimations = new ArrayList<>();
    /** Variant chosen by {@link #startDeathAnimation()} (server-side), so {@link #tickDeath()}
     * holds the corpse exactly as long as the animation that is actually playing. */
    @NonFinal
    @Nullable String currentDeathAnimation = null;
    /** Names of the stagger variants registered via {@link #registerStagger}; one is picked at
     * random when poise breaks. */
    List<String> staggerAnimations = new ArrayList<>();
    /** Absolute tick until which the entity is staggered (stance broken, vulnerable). 0 = not
     * staggered. Driven by the chosen stagger animation's duration. See {@link #isStaggering()}. */
    @NonFinal
    @Getter
    int staggeredUntilTick = 0;
    /** A poise break that arrived under hyper-armor, waiting for the committed action to end before
     * the stagger actually fires. See {@link #requestStagger()} / {@link #tickStagger()}. */
    @NonFinal
    boolean pendingStagger = false;
    /** Safety cap on the falling stage of a {@link #registerFallingDeath} chain: if the corpse
     * never registers a landing (falling into the void, unloaded terrain), the impact stage is
     * forced once {@code deathTime} reaches this. */
    public static final int FALLING_DEATH_TIMEOUT_TICKS = 200;
    /** Falling stage of the two-stage death registered via {@link #registerFallingDeath};
     * loops open-ended while the corpse drops. */
    @NonFinal
    @Nullable String fallingDeathAnimation = null;
    /** Impact stage of the falling-death chain — played when the corpse lands. */
    @NonFinal
    @Nullable String fallingImpactAnimation = null;
    /** deathTime at which the impact stage started; corpse removal counts its duration from here. */
    @NonFinal
    int impactStartDeathTime = 0;

    @Contract("_ -> this")
    public @NotNull MobAnimator<T> register(Animation @NotNull ... anims) {
        for (Animation anim : anims) {
            int layerId = anim.getLayer();
            BlendLayer layer = this.layers.computeIfAbsent(layerId, BlendLayer::new);
            layer.anims.put(anim.getName(), anim);
            if (anim instanceof BaseAnimation base) {
                base.attachAnimator(this);
            }
        }
        return this;
    }

    /**
     * Register one or more animations as death variants. When the entity dies, one is picked
     * automatically ({@link Events#onLivingDeath} — no {@code die()} override needed) and
     * {@link #tickDeath()} keeps the corpse in the world until it finishes instead of vanilla's
     * 20-tick removal. Entities extending the DeluxeLib bases (GuardingMeleeEntity, CortexMonster,
     * AbstractFlyingEntity) get the tickDeath routing for free; anything else must override
     * {@code LivingEntity#tickDeath} to call it.
     *
     * <p>Selection: variants whose {@code setPlayCondition} holds at the moment of death are
     * eligible, and one of them is picked at random. So conditionless variants are plain random
     * alternatives, while conditions carve out contextual deaths (e.g. a flying mob:
     * {@code deathAir.setPlayCondition(a -> this.isFlying())} vs
     * {@code deathGround.setPlayCondition(a -> !this.isFlying())}). The condition is only
     * consulted for selection — death variants are made non-self-interrupting, so a condition
     * flipping mid-animation (the corpse hitting the ground) doesn't cut it short.
     *
     * <p>Register death variants at the layer's top priority so they win over attacks/locomotion,
     * and consider {@code blockAdditive()} so additive layers (look-at) don't animate the corpse.
     */
    @Contract("_ -> this")
    public @NotNull MobAnimator<T> registerDeath(Animation @NotNull ... anims) {
        this.register(anims);
        for (Animation anim : anims) {
            this.deathAnimations.add(anim.getName());
            if (anim instanceof BaseAnimation base) {
                base.setCanInterrupt(false);
            }
        }
        return this;
    }

    /**
     * Register a two-stage falling death. {@code fall} enters the death-variant pool like any
     * {@link #registerDeath} animation — gate it with a play condition such as {@code isFlying()}
     * — and should be REPEATING: it loops open-ended while the corpse drops. The moment the corpse
     * lands (ground contact, water, or the {@link #FALLING_DEATH_TIMEOUT_TICKS} safety cap) it
     * chains into {@code impact} (PLAY_ONCE), and the corpse is removed when that finishes.
     *
     * <p>The dying entity must actually fall: a mob that dies mid-flight has {@code noGravity}
     * set. {@code AbstractFlyingEntity} clears it in {@code die()}; entities not extending it
     * must do the same or the corpse hovers forever and only the timeout ends the chain.
     *
     * <p>Register both stages at the layer's top priority, like other death variants.
     */
    @Contract("_, _ -> this")
    public @NotNull MobAnimator<T> registerFallingDeath(@NotNull Animation fall, @NotNull Animation impact) {
        this.registerDeath(fall);
        this.register(impact);
        if (impact instanceof BaseAnimation base) {
            base.setCanInterrupt(false);
        }
        this.fallingDeathAnimation = fall.getName();
        this.fallingImpactAnimation = impact.getName();
        return this;
    }

    /**
     * Register one or more animations as stagger (stance-break) variants. When poise breaks
     * ({@link #requestStagger()}), one whose play condition holds is picked at random and played;
     * the entity is {@linkplain #isStaggering() staggered} for that animation's duration. Like death
     * variants they're made non-self-interrupting so a play-condition flip mid-stagger can't cut
     * them short.
     *
     * <p>Register at the layer's top priority so a break wins over attacks/guard/locomotion, and
     * configure {@code blockAdditive()} on the animations (a staggered mob shouldn't keep tracking
     * with the look-at layer). Damage immunity is NOT tagged — the whole point is the mob is open.
     */
    @Contract("_ -> this")
    public @NotNull MobAnimator<T> registerStagger(Animation @NotNull ... anims) {
        this.register(anims);
        for (Animation anim : anims) {
            this.staggerAnimations.add(anim.getName());
            if (anim instanceof BaseAnimation base) {
                base.setCanInterrupt(false);
            }
        }
        return this;
    }

    @Contract("_, _ -> this")
    public @NotNull MobAnimator<T> registerWalk(String name, @NotNull AnimSource data) {
        this.walkRegistry.put(name, data.definition());
        return this;
    }

    public @NotNull Animation getByName(String name) {
        for (BlendLayer layer : this.layers.values()) {
            Animation anim = layer.anims.get(name);
            if (anim != null) {
                return anim;
            }
        }
        throw new NoSuchElementException("Animation not found: " + name);
    }

    public @NotNull Animation get(@NotNull Animation animation) {
        return this.getByName(animation.getName());
    }

    public @NotNull Animation getCurrent(int layer) {
        BlendLayer l = this.layers.get(layer);
        return l != null ? l.current() : EMPTY;
    }

    public @Nullable Object getWalkDefinition(String name) {
        return this.walkRegistry.get(name);
    }

    public void tick(int tickCount) {
        ProfilerFiller profiler = this.entity.level().getProfiler();
        profiler.push("mobAnimator");
        for (BlendLayer layer : this.layers.values()) {
            profiler.push("layer" + layer.id);
            for (Animation anim : layer.anims.values()) {
                if (anim.isPlaying()) {
                    profiler.push(anim.getName());
                    anim.tick(tickCount);
                    profiler.pop();
                }
            }
            for (Animation anim : layer.anims.values()) {
                if (!anim.isPlaying() && anim instanceof BaseAnimation base && base.getLoop().repeats() && anim.canPlay()) {
                    // Death variants start only through startDeathAnimation()/the falling-death
                    // chain: a REPEATING variant whose play condition holds on a LIVING entity
                    // (e.g. death_falling gated on isFlying) must not auto-start mid-flight.
                    if (this.deathAnimations.contains(anim.getName())) {
                        continue;
                    }
                    Animation current = layer.current();
                    // <= so an equal-priority CYCLE waits for whatever is playing (e.g. a ONCE
                    // attack at the same priority) instead of piling up on top of it.
                    if (current != EMPTY && current.getPriority() <= base.getPriority()) {
                        continue;
                    }
                    profiler.push(anim.getName());
                    anim.start();
                    anim.tick(tickCount);
                    profiler.pop();
                }
            }
            profiler.pop();
        }
        profiler.push("walkAnim");
        this.walkSelector.accept(this.entity, this);
        profiler.pop();
        profiler.pop();
    }

    public boolean hasDeathAnimations() {
        return !this.deathAnimations.isEmpty();
    }

    /** Server-side: picks a death variant among those whose play condition holds (random when
     * several qualify) and plays it — clients get it through the normal animation sync. When no
     * variant qualifies, none plays and {@link #tickDeath()} falls back to vanilla timing. No-op
     * on the client. Called automatically from {@link Events#onLivingDeath}. */
    public void startDeathAnimation() {
        if (this.deathAnimations.isEmpty() || this.entity.level().isClientSide) {
            return;
        }
        List<String> eligible = new ArrayList<>(this.deathAnimations.size());
        for (String name : this.deathAnimations) {
            if (this.getByName(name).canPlay()) {
                eligible.add(name);
            }
        }
        if (eligible.isEmpty()) {
            return;
        }
        String name = eligible.get(this.entity.getRandom().nextInt(eligible.size()));
        this.currentDeathAnimation = name;
        this.play(this.getByName(name));
    }

    /**
     * Drop-in replacement for {@code LivingEntity#tickDeath}: keeps the corpse until the death
     * variant that actually started has finished (+1 tick so the last frame renders) before the
     * poof and removal. Falls back to vanilla's 20 ticks when no variant started, so base classes
     * can route unconditionally.
     */
    public void tickDeath() {
        ++this.entity.deathTime;
        if (this.entity.level().isClientSide()) {
            return;
        }
        this.tickFallingDeathTransition();
        if (this.entity.deathTime >= this.deathDurationTicks() && !this.entity.isRemoved()) {
            this.entity.level().broadcastEntityEvent(this.entity, (byte) 60);
            this.entity.remove(Entity.RemovalReason.KILLED);
        }
    }

    /** While the falling stage of a {@link #registerFallingDeath} chain is active, watches for
     * the corpse landing (ground contact, water — collision flags never fire on fluids — or the
     * timeout) and chains into the impact stage. Server-side only; the client receives the swap
     * through the normal animation sync. */
    private void tickFallingDeathTransition() {
        if (this.currentDeathAnimation == null
                || !this.currentDeathAnimation.equals(this.fallingDeathAnimation)) {
            return;
        }
        boolean landed = this.entity.onGround() || this.entity.isInWater()
                || this.entity.deathTime >= FALLING_DEATH_TIMEOUT_TICKS;
        if (!landed) {
            return;
        }
        this.currentDeathAnimation = this.fallingImpactAnimation;
        this.impactStartDeathTime = this.entity.deathTime;
        this.play(this.getByName(this.fallingImpactAnimation));
    }

    private int deathDurationTicks() {
        if (this.currentDeathAnimation == null) {
            return 20;
        }
        if (this.currentDeathAnimation.equals(this.fallingDeathAnimation)) {
            // Open-ended fall: unreachable in practice — the landing transition converts to the
            // impact stage at FALLING_DEATH_TIMEOUT_TICKS at the latest; belt-and-braces bound.
            return FALLING_DEATH_TIMEOUT_TICKS + 20;
        }
        if (this.getByName(this.currentDeathAnimation) instanceof BaseAnimation base) {
            int start = this.currentDeathAnimation.equals(this.fallingImpactAnimation)
                    ? this.impactStartDeathTime : 0;
            return start + base.getDuration() + 1;
        }
        return 20;
    }

    /** Extend the trailing invulnerability window to at least {@code untilTick} (absolute tick). */
    public void armInvulnerabilityTrail(int untilTick) {
        if (untilTick > this.invulnerableUntilTick) {
            this.invulnerableUntilTick = untilTick;
        }
    }

    /**
     * True if this entity is currently in a damage-immunity window — either a playing animation is
     * inside its {@link BaseAnimation#isInvulnerableActive() invulnerability window}, or a trailing
     * window from a just-stopped animation is still active. Omnidirectional; the entity composes it
     * with any directional logic (e.g. a shield's frontal arc) in its own {@code hurt()}.
     */
    public boolean isInvulnerable() {
        for (BlendLayer layer : this.layers.values()) {
            for (Animation anim : layer.anims.values()) {
                if (anim instanceof BaseAnimation base && base.isInvulnerableActive()) {
                    return true;
                }
            }
        }
        return this.entity.tickCount < this.invulnerableUntilTick;
    }

    /** True while any currently-playing animation confers hyper-armor (a committed attack). A poise
     * break arriving now is deferred rather than interrupting the swing. */
    public boolean isHyperArmorActive() {
        for (BlendLayer layer : this.layers.values()) {
            for (Animation anim : layer.anims.values()) {
                if (anim.isPlaying() && anim instanceof BaseAnimation base && base.isHyperArmor()) {
                    return true;
                }
            }
        }
        return false;
    }

    /** True while the entity is inside its stagger window (stance broken, open to punishment). */
    public boolean isStaggering() {
        return this.entity.tickCount < this.staggeredUntilTick;
    }

    /**
     * Server-side: a poise break happened. If a hyper-armor action (an attack) is mid-play the
     * stagger is queued and fired the moment it clears (see {@link #tickStagger()}); otherwise it
     * starts immediately. Returns {@code true} only if a stagger actually started this call (so the
     * caller can fire start feedback), {@code false} if deferred, on the client, or no variants.
     */
    public boolean requestStagger() {
        if (this.entity.level().isClientSide || this.staggerAnimations.isEmpty()) {
            return false;
        }
        if (this.isHyperArmorActive()) {
            this.pendingStagger = true;
            return false;
        }
        return this.startStagger();
    }

    /** Server-side per-tick upkeep: fire a stagger that was deferred by hyper-armor once the
     * committed action has ended. Returns {@code true} if it started one this tick. */
    public boolean tickStagger() {
        // A killing blow can land while a stagger is pending (deferred by hyper-armor). Once the
        // entity is dying, drop the pending stagger so it can't fire on top of the death animation.
        if (this.entity.isDeadOrDying()) {
            this.pendingStagger = false;
            return false;
        }
        if (!this.entity.level().isClientSide && this.pendingStagger && !this.isHyperArmorActive()) {
            return this.startStagger();
        }
        return false;
    }

    /** Picks a random eligible stagger variant, plays it, and opens the stagger window for its
     * duration. Returns {@code true} if one started. Server-side; clients receive it through the
     * normal animation sync. */
    public boolean startStagger() {
        if (this.staggerAnimations.isEmpty() || this.entity.level().isClientSide) {
            return false;
        }
        this.pendingStagger = false;
        List<String> eligible = new ArrayList<>(this.staggerAnimations.size());
        for (String name : this.staggerAnimations) {
            if (this.getByName(name).canPlay()) {
                eligible.add(name);
            }
        }
        if (eligible.isEmpty()) {
            return false;
        }
        String name = eligible.get(this.entity.getRandom().nextInt(eligible.size()));
        Animation anim = this.getByName(name);
        int duration = anim instanceof BaseAnimation base ? base.getDuration() : 30;
        this.staggeredUntilTick = this.entity.tickCount + duration;
        this.play(anim);
        return true;
    }

    public boolean play(@NotNull Animation animation) {
        Animation anim = this.getByName(animation.getName());
        int layerId = anim.getLayer();
        BlendLayer layer = this.layers.get(layerId);
        if (layer != null && anim != EMPTY) {
            if (anim.canPlay() && !anim.isPlaying()) {
                for (Animation a : layer.anims.values()) {
                    if (a.isPlaying() && a.getPriority() <= anim.getPriority()) {
                        a.stop();
                    }
                }
                anim.start();
                return true;
            }
        }
        return false;
    }

    public boolean stop(@NotNull Animation animation) {
        Animation anim = this.getByName(animation.getName());
        if (anim != EMPTY && anim.isPlaying()) {
            anim.stop();
            return true;
        }
        return false;
    }

    @Contract(mutates = "this")
    public void setWalk(String name, float speed) {
        this.currentWalkName = name;
        this.walkSpeedModifier = speed;
    }

    public int getAnimationTick(@NotNull String name) {
        Animation anim = this.getByName(name);
        if (anim instanceof BaseAnimation base) {
            return base.getTick();
        }
        return -1;
    }

    public boolean isPlaying(@NotNull String name) {
        return this.getByName(name).isPlaying();
    }

    public boolean isCurrent(@NotNull Animation anim) {
        Animation current = this.getCurrent(anim.getLayer());
        return current != EMPTY && current == anim;
    }

    /** True when any currently-active animation has {@link BaseAnimation#blockAdditive()} set. */
    public boolean isAdditiveBlocked() {
        return this.layers.values().stream()
                .map(BlendLayer::current)
                .anyMatch(a -> a instanceof BaseAnimation base && base.isBlocksAdditive());
    }

    /**
     * True when any currently-active animation has {@link BaseAnimation#locksMovement()} set — the
     * mob should stay planted. Read by
     * {@link net.darkblade.deluxelib.entity.ai.goal.AnimationLockGoal}, which is what actually holds
     * the MOVE/LOOK flags; this method only reports the animation state.
     *
     * <p>Reads each layer's {@link BlendLayer#current() current} animation rather than every playing
     * one, so a lock clip displaced by something higher-priority releases immediately instead of
     * freezing the mob through an animation that is no longer on screen.
     */
    public boolean isMovementLocked() {
        return this.layers.values().stream()
                .map(BlendLayer::current)
                .anyMatch(a -> a instanceof BaseAnimation base && base.isLocksMovement());
    }

    public boolean isAnyPlaying(@NotNull Animation... anims) {
        return Arrays.stream(anims).anyMatch(anim -> this.getByName(anim.getName()).isPlaying());
    }

    public void resetAll() {
        for (BlendLayer layer : this.layers.values()) {
            for (Animation anim : layer.anims.values()) {
                if (anim instanceof BaseAnimation base) {
                    base.setPlaying(false);
                    base.setTicksRemaining(0);
                    base.setTick(0);
                    AnimSource data = base.source();
                    data.reset();
                    data.stop();
                    base.stop();
                }
            }
        }
    }

    @UtilityClass
    @SuppressWarnings("unused")
    @Mod.EventBusSubscriber(modid = DeluxeLib.ID)
    private class Events {
        @SuppressWarnings("CallToPrintStackTrace")
        @SubscribeEvent
        public void onEntityJoinLevel(@NotNull EntityJoinLevelEvent event) {
            if (event.getEntity() instanceof Animatable<?> animatable) {
                try {
                    animatable.registerAnimations();
                } catch (Exception e) {
                    e.printStackTrace();
                }
            }
        }

        @SubscribeEvent
        public void onLivingTick(LivingEvent.@NotNull LivingTickEvent event) {
            if (event.getEntity() instanceof Animatable<?> animatable) {
                animatable.animator().tick(event.getEntity().tickCount);
            }
        }

        /** Starts the death animation for any {@link Animatable} mob with registered death
         * variants. LOWEST priority (and not receiving cancelled events) so a death aborted by
         * another mod — totems, revives — never triggers the animation. */
        @SubscribeEvent(priority = EventPriority.LOWEST)
        public void onLivingDeath(@NotNull LivingDeathEvent event) {
            if (!event.getEntity().level().isClientSide && event.getEntity() instanceof Animatable<?> animatable) {
                animatable.animator().startDeathAnimation();
            }
        }
    }
}
