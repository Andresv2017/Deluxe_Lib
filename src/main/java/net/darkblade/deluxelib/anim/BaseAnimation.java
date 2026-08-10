package net.darkblade.deluxelib.anim;

import lombok.AccessLevel;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.Setter;
import lombok.ToString;
import lombok.experimental.Accessors;
import lombok.experimental.FieldDefaults;
import lombok.experimental.NonFinal;
import lombok.extern.slf4j.Slf4j;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.darkblade.deluxelib.DeluxeLib;
import net.darkblade.deluxelib.network.packet.AnimationSyncClientboundPacket;
import net.darkblade.deluxelib.network.packet.AnimationSyncServerPacket;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;

@Slf4j
@Getter
@Setter
@Accessors(chain = true)
@EqualsAndHashCode(of = "name")
@ToString(onlyExplicitlyIncluded = true)
@FieldDefaults(level = AccessLevel.PROTECTED)
public abstract class BaseAnimation implements Animation {
    @ToString.Include
    final String name;
    final AnimSource data;
    @NonFinal
    @ToString.Include
    int durationTicks;
    @ToString.Include
    final Loop loop;
    boolean canInterrupt = true;
    boolean blocksAdditive = false;
    /** When true, an {@link net.darkblade.deluxelib.entity.ai.goal.AnimationLockGoal} registered on
     * the entity freezes it — navigation stopped, MOVE/LOOK held — for as long as this animation is
     * the active one on its layer. Use it on clips that must play out with the mob planted: the exit
     * clip of an activity chain (so locomotion goals can't resume underneath the last frames of a
     * settle), or a held pose like hanging off a wall. Queried by {@link MobAnimator#isMovementLocked()}. */
    boolean locksMovement = false;
    /** When true, this animation confers hyper-armor: a poise break that lands while it plays is
     * deferred until it finishes instead of interrupting it (a committed attack swing isn't cut
     * mid-motion). Queried by {@link MobAnimator#isHyperArmorActive()}. */
    boolean hyperArmor = false;
    /** Per-animation blend duration override, in ms, for entering/leaving this animation.
     * -1 (default) means "use the KeyframeBlend layer's configured duration". */
    @Setter(AccessLevel.NONE)
    int blendInMs = -1;
    @Setter(AccessLevel.NONE)
    int blendOutMs = -1;
    /** Visual playback rate multiplier (client-side keyframe clock only). Server lifecycle —
     * duration ticks, frame events, cycle restarts — is unaffected. E.g. 0.6 = lazy slow
     * wing strokes for a hover, without re-authoring the keyframes. */
    @Setter(AccessLevel.NONE)
    float playbackSpeed = 1.0F;
    /** When true, this animation grants damage immunity while inside its invulnerability window.
     * The window is [{@link #invulnStartTick}, end-of-animation]. The entity decides what to do
     * with that in its {@code hurt()} — full block, directional block, damage reduction — see
     * {@link MobAnimator#isInvulnerable()}. Reusable for shield guards, dodge i-frames, super-armor. */
    @Setter(AccessLevel.NONE)
    boolean grantsInvulnerability = false;
    /** First tick (inclusive) at which the invulnerability window opens. 0 = whole animation
     * ({@link #invulnerable()}); {@link #invulnerableLastTicks(int)} moves it toward the end so
     * only the tail (e.g. a windup that raises the shield) grants immunity. */
    @Setter(AccessLevel.NONE)
    int invulnStartTick = 0;
    /** Ticks the window lingers after this animation stops. Bridges the 1-tick gap between a ONCE
     * attack ending and its follow-up guard animation starting (MobAnimator ticks before AI goals). */
    @Setter(AccessLevel.NONE)
    int invulnTrailTicks = 0;
    int ticksRemaining = 0;
    @ToString.Include
    boolean playing = false;
    MobAnimator<?> animator;
    @ToString.Include
    @Nullable String nextAnimation = null;
    @ToString.Include
    int tick = 0;
    @ToString.Include
    final int priority;
    @ToString.Include
    final int layer;
    Predicate<BaseAnimation> playCondition = anim -> true;
    private final List<Consumer<LivingEntity>> startActions = new ArrayList<>();
    private final Map<Integer, List<Consumer<LivingEntity>>> frameEvents = new HashMap<>();

    public BaseAnimation(@NotNull String name, @NotNull AnimSource data, @NotNull Loop loop, int layer, int priority, float duration) {
        this.name = name;
        this.data = data;
        this.durationTicks = (int) (duration * 20.0F);
        this.loop = loop;
        this.layer = layer;
        this.priority = priority;
    }

    public @NotNull BaseAnimation blockAdditive() {
        this.blocksAdditive = true;
        return this;
    }

    /** @see #locksMovement */
    public @NotNull BaseAnimation locksMovement() {
        this.locksMovement = true;
        return this;
    }

    /** @see #hyperArmor */
    public @NotNull BaseAnimation hyperArmor() {
        this.hyperArmor = true;
        return this;
    }

    public @NotNull BaseAnimation blendInMs(int ms) {
        this.blendInMs = ms;
        return this;
    }

    public @NotNull BaseAnimation blendOutMs(int ms) {
        this.blendOutMs = ms;
        return this;
    }

    /** @see #playbackSpeed */
    public @NotNull BaseAnimation playbackSpeed(float speed) {
        this.playbackSpeed = speed;
        return this;
    }

    /** Grant damage immunity for the whole time this animation plays. */
    public @NotNull BaseAnimation invulnerable() {
        this.grantsInvulnerability = true;
        this.invulnStartTick = 0;
        return this;
    }

    /** Grant damage immunity only during the final {@code ticks} of this animation — e.g. the tail
     * of an attack where the shield has already swung up into guard. */
    public @NotNull BaseAnimation invulnerableLastTicks(int ticks) {
        this.grantsInvulnerability = true;
        this.invulnStartTick = Math.max(0, this.durationTicks - ticks);
        return this;
    }

    /** Keep the immunity active this many ticks after the animation stops. Requires the animation
     * to grant immunity ({@link #invulnerable()} / {@link #invulnerableLastTicks(int)}). */
    public @NotNull BaseAnimation invulnerableTrailTicks(int ticks) {
        this.invulnTrailTicks = Math.max(0, ticks);
        return this;
    }

    /** True while this animation is playing and inside its invulnerability window. */
    public boolean isInvulnerableActive() {
        return this.playing && this.grantsInvulnerability && this.tick >= this.invulnStartTick;
    }

    public @NotNull BaseAnimation onStart(@NotNull Consumer<LivingEntity> action) {
        this.startActions.add(action);
        return this;
    }

    public @NotNull BaseAnimation onFrame(int atTick, @NotNull Consumer<LivingEntity> action) {
        this.frameEvents.computeIfAbsent(atTick, k -> new ArrayList<>()).add(action);
        return this;
    }

    public void attachAnimator(@NotNull MobAnimator<?> animator) {
        this.animator = animator;
        this.source().setEntity(animator.getEntity());
    }

    @Override
    public boolean canPlay() {
        return this.playCondition.test(this);
    }

    @Override
    public void tick(int tick) {
        if (!this.playing) {
            return;
        }
        // Play-condition interruption is server-authoritative only: conditions commonly read
        // server-only AI state (e.g. a Goal's internal phase) that's never updated on the client
        // copy of that state, so a client-side self-interrupt would fight the server's sync
        // packets every tick (start from server, immediate self-stop from client, repeat).
        // The client just renders whatever the server's sync packets tell it to play.
        boolean clientSide = this.animator != null && this.animator.getEntity().level().isClientSide;
        if (!clientSide && !this.canPlay()) {
            if (this.canInterrupt) {
                this.stop();
                return;
            }
        }
        List<Consumer<LivingEntity>> events = this.frameEvents.get(this.tick);
        if (events != null && this.animator != null && !clientSide) {
            LivingEntity entity = this.animator.getEntity();
            events.forEach(e -> e.accept(entity));
        }
        this.tick++;
        if (--this.ticksRemaining <= 0) {
            if (this.loop.repeats() && (clientSide || this.canPlay())) {
                this.restartCycle();
            } else {
                this.stop();
                this.triggerNextAnimation();
            }
        }
    }

    protected final void restartCycle() {
        this.ticksRemaining = this.getDuration();
        this.tick = 0;
        // The visual clock is deliberately NOT reset here: looping definitions already loop by
        // time-modulo in the interpolator, and a reset would snap a playback-speed-scaled (or
        // length-mismatched) loop back to frame 0 every server cycle. CYCLE animations are
        // expected to use looping definitions.
    }

    @Override
    public void start() {
        if (this.playing) {
            return;
        }
        this.syncPlay(this.animator.getEntity(), this.name, this.nextAnimation);
        this.startInternal();
    }

    public void stopInternal() {
        if (!this.playing) {
            return;
        }
        if (MobAnimator.DEBUG && this.animator != null) {
            LivingEntity e = this.animator.getEntity();
            log.info("[DLXANIM] {} e{} t{} STOP  {} (at anim tick {})",
                    e.level().isClientSide ? "C" : "S", e.getId(), e.tickCount, this.name, this.tick);
        }
        this.playing = false;
        this.source().stop();
        // Arm the trailing immunity window as the animation ends, so it bridges into whatever plays
        // next. Only if the window had actually opened — an attack interrupted before its tail
        // reached the invulnerable range must not hand out trail immunity it never earned.
        // Runs on whichever side called stop; the server's timer is what hurt() reads.
        if (this.grantsInvulnerability && this.invulnTrailTicks > 0 && this.animator != null
                && this.tick >= this.invulnStartTick) {
            this.animator.armInvulnerabilityTrail(this.animator.getEntity().tickCount + this.invulnTrailTicks);
        }
    }

    public void startInternal() {
        if (this.playing) {
            return;
        }
        if (MobAnimator.DEBUG && this.animator != null) {
            LivingEntity e = this.animator.getEntity();
            log.info("[DLXANIM] {} e{} t{} START {}",
                    e.level().isClientSide ? "C" : "S", e.getId(), e.tickCount, this.name);
        }
        this.playing = true;
        this.ticksRemaining = this.getDuration();
        this.tick = 0;
        if (this.animator != null) {
            this.source().start(this.animator.getEntity().tickCount);
            if (!this.startActions.isEmpty() && !this.animator.getEntity().level().isClientSide) {
                LivingEntity entity = this.animator.getEntity();
                this.startActions.forEach(a -> a.accept(entity));
            }
        } else {
            this.source().reset();
        }
    }

    @Override
    public void stop() {
        if (!this.playing) {
            return;
        }
        this.syncStop(this.animator.getEntity());
        this.stopInternal();
    }

    protected void triggerNextAnimation() {
        if (this.nextAnimation != null && this.animator != null) {
            Animation next = this.animator.getByName(this.nextAnimation);
            if (!next.isPlaying() && next.canPlay()) {
                next.start();
            }
        }
    }

    public void syncPlay(@NotNull LivingEntity entity, @NotNull String name, @Nullable String next) {
        if (entity.level().isClientSide) {
            DeluxeLib.NETWORK.sendToServer(new AnimationSyncServerPacket(entity.getId(), name, false, next));
        } else {
            DeluxeLib.NETWORK.sendToPlayersInLevel((ServerLevel) entity.level(), new AnimationSyncClientboundPacket(entity.getId(), name, false, next));
        }
    }

    public void syncStop(@NotNull LivingEntity entity) {
        if (entity.level().isClientSide) {
            DeluxeLib.NETWORK.sendToServer(new AnimationSyncServerPacket(entity.getId(), this.name, true, null));
        } else {
            DeluxeLib.NETWORK.sendToPlayersInLevel((ServerLevel) entity.level(), new AnimationSyncClientboundPacket(entity.getId(), this.name, true, null));
        }
    }

    @Override
    public @NotNull AnimSource source() {
        return this.data;
    }

    @Override
    public int getLayer() {
        return this.layer;
    }

    public int getDuration() {
        return this.durationTicks;
    }

    @Override
    public boolean canInterrupt() {
        return false;
    }
}
