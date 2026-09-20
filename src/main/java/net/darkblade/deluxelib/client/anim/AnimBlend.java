package net.darkblade.deluxelib.client.anim;

import lombok.experimental.UtilityClass;
import net.minecraft.client.animation.AnimationDefinition;
import net.minecraft.client.animation.KeyframeAnimations;
import net.minecraft.client.model.HierarchicalModel;
import net.minecraft.util.Mth;
import net.darkblade.deluxelib.DeluxeLib;
import net.darkblade.deluxelib.anim.BaseAnimation;
import net.darkblade.deluxelib.anim.Animation;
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
import java.util.concurrent.ConcurrentHashMap;

@UtilityClass
@OnlyIn(Dist.CLIENT)
public final class AnimBlend {
    /** Keyed by entity id. Concurrent because the cleanup handler below runs on whichever thread
     * removed the entity, and the reads happen on the render thread; a plain HashMap corrupts (or
     * throws ConcurrentModificationException out of computeIfAbsent) when the two overlap. The
     * side guard in {@link Events#onEntityLeaveLevel} is the real fix — this is the safety net. */
    private final Map<Integer, Map<Integer, BlendState>> ENTITY_STATES = new ConcurrentHashMap<>();
    private final Map<Integer, WalkBlendState> WALK_STATES = new ConcurrentHashMap<>();
    private final Vector3f WALK_CACHE = new Vector3f();

    private @NotNull BlendState getState(int entityId, int layer) {
        return ENTITY_STATES.computeIfAbsent(entityId, k -> new HashMap<>()).computeIfAbsent(layer, k -> new BlendState());
    }

    private @NotNull WalkBlendState getWalkState(int entityId) {
        return WALK_STATES.computeIfAbsent(entityId, k -> new WalkBlendState());
    }

    public void applyBlended(@NotNull HierarchicalModel<?> model, @NotNull MobAnimator<?> animator, float ageTicks, long duration, int layer) {
        Animation current = animator.getCurrent(layer);
        String curName = (current != MobAnimator.EMPTY && animator.isPlaying(current.getName())) ? current.getName() : null;
        BlendState state = getState(animator.getEntity().getId(), layer);
        state.update(curName, duration, ageTicks, animator);
        if (curName != null) {
            try {
                Animation cur = animator.getByName(curName);
                float speed = cur instanceof BaseAnimation base ? base.getPlaybackSpeed() : 1.0F;
                cur.source().updateTime(ageTicks, speed);
            } catch (Exception ignored) {
                // animation no longer registered — nothing to advance this frame
            }
        }
        List<AnimSample> instances = state.collect(animator);
        if (!instances.isEmpty()) {
            KeyframeBlender.blend(model, instances);
        }
    }

    private static final class WalkBlendState {
        String lastAnim, prevAnim;
        float blend = 1.0F, lastAgeTicks = 0.0F;
        /** Shared normalized stride phase [0,1) both gaits are sampled at — see phase-matching
         * comment in {@link #applyWalk}. */
        float phase = 0.0F;
        long lastAccumMs = -1L;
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
        float deltaTicks = Math.max(0.0F, currentAgeTicks - state.lastAgeTicks);
        state.lastAgeTicks = currentAgeTicks;
        if (state.blend < 1.0F) {
            state.blend = Math.min(1.0F, state.blend + (deltaTicks * 50.0F) / (float) duration);
        }
        float eased = smoothstep(state.blend);
        AnimationDefinition curDef = (AnimationDefinition) animator.getWalkDefinition(curName);
        AnimationDefinition prevDef = (state.prevAnim != null && state.blend < 1.0F)
                ? (AnimationDefinition) animator.getWalkDefinition(state.prevAnim) : null;

        // Phase matching (sync markers): gaits with different cycle lengths are sampled at the
        // same normalized stride phase, not the same accumulated time — same-time sampling puts
        // each clip at a different beat of its stride and the crossfade averages mismatched foot
        // placements ("rubber legs"). The phase advances by distance travelled over the blended
        // cycle length, so cadence also morphs smoothly across the transition.
        long rawAccumMs = (long) (limbSwing * 50.0F * animator.getWalkSpeedModifier());
        float curLenMs = curDef != null ? curDef.lengthInSeconds() * 1000.0F : 0.0F;
        float prevLenMs = prevDef != null ? prevDef.lengthInSeconds() * 1000.0F : curLenMs;
        if (state.lastAccumMs < 0L) {
            state.phase = curLenMs > 0.0F ? (rawAccumMs / curLenMs) % 1.0F : 0.0F;
        } else {
            float blendedLenMs = prevDef != null ? Mth.lerp(eased, prevLenMs, curLenMs) : curLenMs;
            if (blendedLenMs > 0.0F) {
                state.phase = (state.phase + Math.max(0L, rawAccumMs - state.lastAccumMs) / blendedLenMs) % 1.0F;
            }
        }
        state.lastAccumMs = rawAccumMs;

        float walkWeight = Math.min(limbSwingAmount, 1.0F);
        if (walkWeight <= 0.001F) {
            state.prevAnim = null;
            return;
        }
        if (prevDef != null) {
            KeyframeAnimations.animate(model, prevDef, (long) (state.phase * prevLenMs), walkWeight * (1.0F - eased), WALK_CACHE);
        }
        if (curDef != null) {
            KeyframeAnimations.animate(model, curDef, (long) (state.phase * curLenMs), prevDef != null ? walkWeight * eased : walkWeight, WALK_CACHE);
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
            // EntityLeaveLevelEvent fires on both logical sides, and @EventBusSubscriber's
            // value = Dist.CLIENT only restricts the physical distribution: in single player the
            // integrated server fires it on the SERVER thread, so removing there races the render
            // thread reading these maps (a /kill on a DeluxeLib mob crashed with
            // ConcurrentModificationException out of getState). Blend state is client-only, so the
            // server-side removal has nothing to clean up anyway.
            if (!event.getLevel().isClientSide()) {
                return;
            }
            ENTITY_STATES.remove(event.getEntity().getId());
            WALK_STATES.remove(event.getEntity().getId());
        }


        @SubscribeEvent
        public void onClientLogout(ClientPlayerNetworkEvent.@NotNull LoggingOut event) {
            ENTITY_STATES.clear();
            WALK_STATES.clear();
        }
    }
}
