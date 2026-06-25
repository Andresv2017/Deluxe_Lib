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
import java.util.List;

@Slf4j
@Getter
@Setter
@Accessors(chain = true)
@EqualsAndHashCode(of = "name")
@ToString(onlyExplicitlyIncluded = true)
@FieldDefaults(level = AccessLevel.PROTECTED)
public abstract class BaseAnimation implements IAnimation {
    @ToString.Include
    final String name;
    final AnimData data;
    @NonFinal
    @ToString.Include
    int durationTicks;
    @ToString.Include
    final Loop loop;
    boolean canInterrupt = true;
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
    IPlayCondition playCondition = anim -> true;
    final List<AnimationListener> listeners = new ArrayList<>();

    public BaseAnimation(@NotNull String name, @NotNull AnimData data, @NotNull Loop loop, int layer, int priority, float duration) {
        this.name = name;
        this.data = data;
        this.durationTicks = (int) (duration * 20.0F);
        this.loop = loop;
        this.layer = layer;
        this.priority = priority;
    }

    public @NotNull BaseAnimation addListener(@NotNull AnimationListener listener) {
        this.listeners.add(listener);
        return this;
    }

    public void attachAnimator(@NotNull MobAnimator<?> animator) {
        this.animator = animator;
        this.getData().setEntity(animator.getEntity());
    }

    @Override
    public boolean canPlay() {
        return this.playCondition.canPlay(this);
    }

    @Override
    public void tick(int tick) {
        if (!this.playing) {
            return;
        }
        if (!this.canPlay()) {
            if (this.canInterrupt) {
                if (this.animator != null) {
                    this.syncStop(this.animator.getEntity());
                }
                this.stop();
                return;
            }
        }
        this.listeners.forEach(listener -> listener.onTick(this, this.tick));
        this.tick++;
        if (--this.ticksRemaining <= 0) {
            if (this.loop == Loop.CYCLE && this.canPlay()) {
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
        if (this.animator != null) {
            this.getData().start(this.animator.getEntity().tickCount);
        } else {
            this.getData().reset();
        }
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
        this.playing = false;
        this.getData().stop();
        this.listeners.forEach(listener -> listener.onEnd(this));
    }

    public void startInternal() {
        if (this.playing) {
            return;
        }
        this.playing = true;
        this.ticksRemaining = this.getDuration();
        this.tick = 0;
        if (this.animator != null) {
            this.getData().start(this.animator.getEntity().tickCount);
        } else {
            this.getData().reset();
        }
        this.listeners.forEach(listener -> listener.onStart(this));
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
            IAnimation next = this.animator.getByName(this.nextAnimation);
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
    public @NotNull AnimData getData() {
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
