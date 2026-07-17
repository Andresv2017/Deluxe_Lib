package net.darkblade.deluxelib.client.anim;

import net.minecraft.client.animation.AnimationDefinition;
import net.darkblade.deluxelib.anim.BaseAnimation;
import net.darkblade.deluxelib.anim.Animation;
import net.darkblade.deluxelib.anim.MobAnimator;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;

/**
 * N-way blend state for one entity's animation layer. Unlike a fixed 2-slot prev/current
 * scheme, any number of animations can be simultaneously fading out here — necessary because
 * a fast interruption (e.g. idle→walk cut off mid-blend by an attack) would otherwise force
 * one of the two in-progress poses to be dropped outright, producing a visible pop.
 */
@OnlyIn(Dist.CLIENT)
public final class BlendState {

    /** An animation that stopped being "current" and is fading out of the mix. Frozen at
     * whatever pose (accumulated time) it had reached the moment it was displaced. */
    private static final class FadingLayer {
        final String name;
        final long frozenAccumMs;
        final long fadeDurationMs;
        float weight;

        FadingLayer(String name, long frozenAccumMs, float weight, long fadeDurationMs) {
            this.name = name;
            this.frozenAccumMs = frozenAccumMs;
            this.weight = weight;
            this.fadeDurationMs = fadeDurationMs;
        }
    }

    private final List<FadingLayer> fading = new ArrayList<>();
    private String currentAnim;
    private float currentBlendProgress = 1.0F;
    private long currentBlendDurationMs;
    private float lastAgeTicks = 0.0F;

    /**
     * @param newAnimName    name of whatever is currently playing at highest priority (or null),
     *                       from {@code animator.getCurrent(layer)}
     * @param defaultDurationMs fallback duration (ms) for animations that don't set their own
     *                       {@link BaseAnimation#blendInMs(int)}/{@link BaseAnimation#blendOutMs(int)}
     */
    public void update(@Nullable String newAnimName, long defaultDurationMs, float ageInTicks, @NotNull MobAnimator<?> animator) {
        float deltaTicks = Math.max(0, ageInTicks - this.lastAgeTicks);
        this.lastAgeTicks = ageInTicks;
        long deltaMs = (long) (deltaTicks * 1000.0F / 20.0F);

        if (!Objects.equals(newAnimName, this.currentAnim)) {
            boolean isFirstEver = this.currentAnim == null && this.fading.isEmpty();

            float resumedWeight = -1.0F;
            for (Iterator<FadingLayer> it = this.fading.iterator(); it.hasNext(); ) {
                FadingLayer f = it.next();
                if (Objects.equals(f.name, newAnimName)) {
                    resumedWeight = f.weight;
                    it.remove();
                    break;
                }
            }

            // Deliberately independent durations (fast-in/slow-out): the incoming clip ramps
            // over its own blendInMs while the displaced one fades over its own blendOutMs.
            // Excess weight (out > in, the follow-through case) is renormalized away by
            // KeyframeBlender. The displaced clip is however SUSTAINED to at least blendInMs:
            // if it expired first (out < in, e.g. a slow settle into a broad pose), the weight
            // deficit would read as a mid-transition dip toward the model's rest pose. A layer
            // going empty (newAnimName == null) has nothing to sustain for — there the deficit
            // toward rest pose IS the fade-out.
            long fadeOutMs = resolveBlendOut(this.currentAnim, defaultDurationMs, animator);
            long blendInMs = resolveBlendIn(newAnimName, defaultDurationMs, animator);
            if (newAnimName != null) {
                fadeOutMs = Math.max(fadeOutMs, blendInMs);
            }

            if (this.currentAnim != null) {
                long frozenAccum = 0L;
                try {
                    frozenAccum = animator.getByName(this.currentAnim).source().getAccumulatedTime();
                } catch (Exception ignored) {
                    // animation no longer registered — drop it silently, nothing to freeze
                }
                this.fading.add(0, new FadingLayer(this.currentAnim, frozenAccum, this.currentBlendProgress, fadeOutMs));
            }

            this.currentAnim = newAnimName;
            this.currentBlendDurationMs = blendInMs;
            this.currentBlendProgress = isFirstEver ? 1.0F : (resumedWeight >= 0.0F ? 1.0F - resumedWeight : 0.0F);
        }

        if (this.currentBlendProgress < 1.0F) {
            if (this.currentBlendDurationMs > 0) {
                this.currentBlendProgress = Math.min(1.0F, this.currentBlendProgress + (float) deltaMs / this.currentBlendDurationMs);
            } else {
                this.currentBlendProgress = 1.0F;
            }
        }

        this.fading.removeIf(f -> {
            if (f.fadeDurationMs > 0) {
                f.weight = Math.max(0.0F, f.weight - (float) deltaMs / f.fadeDurationMs);
            } else {
                f.weight = 0.0F;
            }
            return f.weight <= 0.001F;
        });
    }

    public @NotNull List<AnimSample> collect(@NotNull MobAnimator<?> animator) {
        List<AnimSample> instances = new ArrayList<>();
        for (FadingLayer f : this.fading) {
            try {
                Animation anim = animator.getByName(f.name);
                if (anim.source().isNoBlendAtEnd()) {
                    continue;
                }
                float w = smoothstep(f.weight);
                if (w <= 0.001F) {
                    continue;
                }
                instances.add(new AnimSample((AnimationDefinition) anim.source().definition(), f.frozenAccumMs, w));
            } catch (Exception ignored) {
                // animation no longer registered — skip this layer
            }
        }
        if (this.currentAnim != null) {
            try {
                Animation cur = animator.getByName(this.currentAnim);
                instances.add(new AnimSample((AnimationDefinition) cur.source().definition(),
                        cur.source().getAccumulatedTime(), smoothstep(this.currentBlendProgress)));
            } catch (Exception ignored) {
                // animation no longer registered — nothing to render this frame
            }
        }
        return instances;
    }

    /** {@code outgoing.blendOutMs}, falling back to {@code defaultMs} when unset (sentinel -1)
     * or when the animation can't be resolved. */
    private static long resolveBlendOut(@Nullable String outgoingName, long defaultMs, @NotNull MobAnimator<?> animator) {
        if (outgoingName == null) {
            return defaultMs;
        }
        try {
            Animation outgoing = animator.getByName(outgoingName);
            if (outgoing instanceof BaseAnimation base && base.getBlendOutMs() >= 0) {
                return base.getBlendOutMs();
            }
        } catch (Exception ignored) {
            // unresolved name — fall back to defaultMs
        }
        return defaultMs;
    }

    /** {@code incoming.blendInMs}, falling back to {@code defaultMs} when unset (sentinel -1)
     * or when the animation can't be resolved. */
    private static long resolveBlendIn(@Nullable String incomingName, long defaultMs, @NotNull MobAnimator<?> animator) {
        if (incomingName == null) {
            return defaultMs;
        }
        try {
            Animation incoming = animator.getByName(incomingName);
            if (incoming instanceof BaseAnimation base && base.getBlendInMs() >= 0) {
                return base.getBlendInMs();
            }
        } catch (Exception ignored) {
            // unresolved name — fall back to defaultMs
        }
        return defaultMs;
    }

    /** Non-linear ease so a mix spends less time near the ambiguous 50/50 midpoint. */
    private static float smoothstep(float t) {
        return t * t * (3.0F - 2.0F * t);
    }
}
