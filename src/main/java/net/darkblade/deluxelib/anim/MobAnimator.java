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
    public static final boolean DEBUG = false;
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
        if (this.entity.deathTime >= this.deathDurationTicks()
                && !this.entity.level().isClientSide() && !this.entity.isRemoved()) {
            this.entity.level().broadcastEntityEvent(this.entity, (byte) 60);
            this.entity.remove(Entity.RemovalReason.KILLED);
        }
    }

    private int deathDurationTicks() {
        if (this.currentDeathAnimation != null
                && this.getByName(this.currentDeathAnimation) instanceof BaseAnimation base) {
            return base.getDuration() + 1;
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
