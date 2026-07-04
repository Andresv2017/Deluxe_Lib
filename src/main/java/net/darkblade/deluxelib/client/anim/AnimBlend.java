package net.darkblade.deluxelib.client.anim;

import lombok.experimental.UtilityClass;
import net.minecraft.client.animation.AnimationDefinition;
import net.minecraft.client.animation.KeyframeAnimations;
import net.minecraft.client.model.HierarchicalModel;
import net.darkblade.deluxelib.DeluxeLib;
import net.darkblade.deluxelib.anim.BaseAnimation;
import net.darkblade.deluxelib.anim.IAnimation;
import net.darkblade.deluxelib.anim.MobAnimator;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.jetbrains.annotations.NotNull;
import org.joml.Vector3f;

import java.util.*;

@UtilityClass
@OnlyIn(Dist.CLIENT)
public final class AnimBlend {
    private final Map<Integer, Map<Integer, BlendState>> ENTITY_STATES = new HashMap<>();
    private final Map<Integer, WalkBlendState> WALK_STATES = new HashMap<>();
    private final Vector3f WALK_CACHE = new Vector3f();

    private @NotNull BlendState getState(int entityId, int layer) {
        return ENTITY_STATES.computeIfAbsent(entityId, k -> new HashMap<>()).computeIfAbsent(layer, k -> new BlendState());
    }

    private @NotNull WalkBlendState getWalkState(int entityId) {
        return WALK_STATES.computeIfAbsent(entityId, k -> new WalkBlendState());
    }

    public void applyBlended(@NotNull HierarchicalModel<?> model, @NotNull MobAnimator<?> animator, float ageTicks, long duration, int layer) {
        IAnimation current = animator.getCurrent(layer);
        String curName = (current != MobAnimator.EMPTY && animator.isPlaying(current.getName())) ? current.getName() : null;
        BlendState state = getState(animator.getEntity().getId(), layer);
        state.update(curName, duration, ageTicks, animator);
        if (curName != null) {
            try {
                IAnimation cur = animator.getByName(curName);
                float speed = cur instanceof BaseAnimation base ? base.getPlaybackSpeed() : 1.0F;
                cur.getData().updateTime(ageTicks, speed);
            } catch (Exception ignored) {
                // animation no longer registered — nothing to advance this frame
            }
        }
        List<AnimInstance> instances = state.collect(animator);
        if (!instances.isEmpty()) {
            BlendAnimInterpolator.apply(model, instances);
        }
    }

    private static final class WalkBlendState {
        String lastAnim, prevAnim;
        float blend = 1.0F, lastAgeTicks = 0.0F;
    }

    public void applyWalk(@NotNull HierarchicalModel<?> model, @NotNull MobAnimator<?> animator, float limbSwing, float limbSwingAmount, float partialTick, long duration) {
        WalkBlendState state = getWalkState(animator.getEntity().getId());
        String curName = animator.getCurrentWalkName();
        float currentAgeTicks = animator.getEntity().tickCount + partialTick;
        if (!Objects.equals(curName, state.lastAnim)) {
            state.prevAnim = state.lastAnim;
            state.lastAnim = curName;
            state.blend = 0.0F;
        }
        float deltaTicks = currentAgeTicks - state.lastAgeTicks;
        if (deltaTicks < 0) {
            deltaTicks = 0;
        }
        state.lastAgeTicks = currentAgeTicks;
        if (state.blend < 1.0F) {
            state.blend += (deltaTicks * 50.0F) / (float) duration;
            if (state.blend > 1.0F) {
                state.blend = 1.0F;
            }
        }
        float walkWeight = Math.min(limbSwingAmount, 1.0F);
        if (walkWeight <= 0.001F) {
            state.prevAnim = null;
            return;
        }
        long curAccum = (long) (limbSwing * 50.0F * animator.getWalkSpeedModifier());
        float eased = smoothstep(state.blend);
        if (state.prevAnim != null && state.blend < 1.0F) {
            AnimationDefinition prevDef = (AnimationDefinition) animator.getWalkDefinition(state.prevAnim);
            if (prevDef != null) {
                KeyframeAnimations.animate(model, prevDef, curAccum, walkWeight * (1.0F - eased), WALK_CACHE);
            }
        }
        AnimationDefinition curDef = (AnimationDefinition) animator.getWalkDefinition(curName);
        if (curDef != null) {
            KeyframeAnimations.animate(model, curDef, curAccum, state.prevAnim != null ? walkWeight * eased : walkWeight, WALK_CACHE);
        }
        if (state.blend >= 1.0F) {
            state.prevAnim = null;
        }
    }

    private float smoothstep(float t) {
        return t * t * (3.0F - 2.0F * t);
    }

    @UtilityClass
    @Mod.EventBusSubscriber(modid = DeluxeLib.ID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
    private class Events {
        @SubscribeEvent
        public void onEntityLeaveLevel(@NotNull EntityLeaveLevelEvent event) {
            ENTITY_STATES.remove(event.getEntity().getId());
            WALK_STATES.remove(event.getEntity().getId());
        }

        /** Entity ids restart when joining another world/server, so per-id state must not survive
         *  a session — a recycled id would hand a fresh entity a stale blend pose. */
        @SubscribeEvent
        public void onClientLogout(ClientPlayerNetworkEvent.@NotNull LoggingOut event) {
            ENTITY_STATES.clear();
            WALK_STATES.clear();
        }
    }
}
