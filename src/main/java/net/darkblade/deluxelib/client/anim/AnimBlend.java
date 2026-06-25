package net.darkblade.deluxelib.client.anim;

import lombok.experimental.UtilityClass;
import net.minecraft.client.animation.AnimationDefinition;
import net.minecraft.client.animation.KeyframeAnimations;
import net.minecraft.client.model.HierarchicalModel;
import net.darkblade.deluxelib.DeluxeLib;
import net.darkblade.deluxelib.anim.IAnimation;
import net.darkblade.deluxelib.anim.MobAnimator;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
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
    private final int WALK_LAYER = -1;
    private final Vector3f WALK_CACHE = new Vector3f();

    private @NotNull BlendState getState(int entityId, int layer) {
        return ENTITY_STATES.computeIfAbsent(entityId, k -> new HashMap<>()).computeIfAbsent(layer, k -> new BlendState());
    }

    public void applyBlended(@NotNull HierarchicalModel<?> model, @NotNull MobAnimator<?> animator, float ageTicks, long duration, int layer) {
        IAnimation current = animator.getCurrent(layer);
        String curName = (current != MobAnimator.EMPTY && animator.isPlaying(current.getName())) ? current.getName() : null;
        BlendState state = getState(animator.getEntity().getId(), layer);
        state.update(curName, duration, ageTicks, animator);
        List<AnimInstance> instances = new ArrayList<>();
        if (state.prevAnim != null && state.blend < 1.0F) {
            IAnimation prev = animator.getByName(state.prevAnim);
            if (!prev.getData().isNoBlendAtEnd()) {
                instances.add(new AnimInstance((AnimationDefinition) prev.getData().getDefinition(), state.prevAccum, 1.0F - state.blend));
            }
        }
        if (curName != null) {
            IAnimation cur = animator.getByName(curName);
            cur.getData().updateTime(ageTicks, 1.0F);
            float weight = 1.0F;
            if (state.prevAnim != null && state.blend < 1.0F) {
                IAnimation prev = animator.getByName(state.prevAnim);
                if (!prev.getData().isNoBlendAtEnd()) {
                    weight = state.blend;
                }
            }
            instances.add(new AnimInstance((AnimationDefinition) cur.getData().getDefinition(), cur.getData().getAccumulatedTime(), weight));
        }
        if (!instances.isEmpty()) {
            BlendAnimInterpolator.apply(model, instances);
        }
        if (state.blend >= 1.0F) {
            state.resetPrev();
        }
    }

    public void applyWalk(@NotNull HierarchicalModel<?> model, @NotNull MobAnimator<?> animator, float limbSwing, float limbSwingAmount, float partialTick, long duration) {
        BlendState state = getState(animator.getEntity().getId(), WALK_LAYER);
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
        if (state.prevAnim != null && state.blend < 1.0F) {
            AnimationDefinition prevDef = (AnimationDefinition) animator.getWalkDefinition(state.prevAnim);
            if (prevDef != null) {
                KeyframeAnimations.animate(model, prevDef, curAccum, walkWeight * (1.0F - state.blend), WALK_CACHE);
            }
        }
        AnimationDefinition curDef = (AnimationDefinition) animator.getWalkDefinition(curName);
        if (curDef != null) {
            KeyframeAnimations.animate(model, curDef, curAccum, state.prevAnim != null ? walkWeight * state.blend : walkWeight, WALK_CACHE);
        }
        if (state.blend >= 1.0F) {
            state.prevAnim = null;
        }
    }

    @UtilityClass
    @Mod.EventBusSubscriber(modid = DeluxeLib.ID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
    private class Events {
        @SubscribeEvent
        public void onEntityLeaveLevel(@NotNull EntityLeaveLevelEvent event) {
            ENTITY_STATES.remove(event.getEntity().getId());
        }
    }
}
