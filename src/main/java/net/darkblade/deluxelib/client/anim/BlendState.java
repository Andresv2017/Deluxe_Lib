package net.darkblade.deluxelib.client.anim;

import lombok.extern.slf4j.Slf4j;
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
@Slf4j
@OnlyIn(Dist.CLIENT)
public final class BlendState {

    /** An animation that stopped being "current" and is fading out of the mix. A displaced
     * PLAY_ONCE clip keeps advancing during the fade ({@code advance}) so an interrupted action
     * completes its arc while losing influence — follow-through. A displaced LOOP is frozen at
     * the pose it had: a cycle has no arc to complete, and letting it run visibly pumps the
     * stride through the fade (a 0.5s run cycle inside a 200-400ms fade into a held guard pose
     * reads as the shield being raised twice).
     *
     * <p>Weights are RENDER-space (already eased): {@code startWeight} is exactly what the clip
     * was contributing the instant it was displaced, and the fade eases it to 0 over the FULL
     * {@code fadeDurationMs}. Decaying raw weight at a fixed 1/duration rate instead kills a
     * layer displaced mid-blend (weight 0.3) in a third of its fade while the incoming clip is
     * still ramping — the weight hole reads as the mix dipping toward the model's rest pose. */
    private static final class FadingLayer {
        final String name;
        final long fadeDurationMs;
        final float playbackSpeed;
        final boolean advance;
        final float startWeight;
        float fadeProgress;
        long accumMs;

        FadingLayer(String name, long accumMs, float startWeight, long fadeDurationMs, float playbackSpeed, boolean advance) {
            this.name = name;
            this.accumMs = accumMs;
            this.startWeight = startWeight;
            this.fadeDurationMs = fadeDurationMs;
            this.playbackSpeed = playbackSpeed;
            this.advance = advance;
        }

        float renderWeight() {
            return this.startWeight * smoothstep(1.0F - this.fadeProgress);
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
                    resumedWeight = f.renderWeight();
                    // Pose continuity on resume: the server restarted the clip, so its visual
                    // clock is back at 0 while the fading layer was showing the pose at the
                    // displaced time — at high resume weight that difference reads as a quick
                    // 1-frame posture snap. A loop's cycle phase is arbitrary, so seek the
                    // clock back to the pose being shown. PLAY_ONCE restarts are genuine
                    // replays and must start at 0.
                    try {
                        Animation resumed = animator.getByName(f.name);
                        if (resumed instanceof BaseAnimation base && base.getLoop().repeats()) {
                            resumed.source().seekTo(f.accumMs);
                        }
                    } catch (Exception ignored) {
                        // animation no longer registered — weight continuity still applies
                    }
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
                long displacedAccum = 0L;
                float outgoingSpeed = 1.0F;
                boolean outgoingAdvances = false;
                try {
                    Animation outgoing = animator.getByName(this.currentAnim);
                    displacedAccum = outgoing.source().getAccumulatedTime();
                    if (outgoing instanceof BaseAnimation base) {
                        outgoingSpeed = base.getPlaybackSpeed();
                        outgoingAdvances = !base.getLoop().repeats();
                    }
                } catch (Exception ignored) {
                    // animation no longer registered — drop it silently, nothing to capture
                }
                this.fading.add(0, new FadingLayer(this.currentAnim, displacedAccum, smoothstep(this.currentBlendProgress), fadeOutMs, outgoingSpeed, outgoingAdvances));
            }

            if (MobAnimator.DEBUG) {
                StringBuilder fades = new StringBuilder();
                for (FadingLayer f : this.fading) {
                    fades.append(f.name).append(':').append(String.format("%.2f", f.renderWeight())).append(' ');
                }
                log.info("[DLXANIM] C e{} t{} BLEND '{}' -> '{}' in={}ms out={}ms fading=[{}]",
                        animator.getEntity().getId(), animator.getEntity().tickCount,
                        this.currentAnim, newAnimName, blendInMs, fadeOutMs, fades.toString().trim());
            }

            this.currentAnim = newAnimName;
            this.currentBlendDurationMs = blendInMs;
            // Resume continuity: the resumed clip must keep RENDERING the weight it had as a
            // fading layer, and collect() renders smoothstep(progress) — so map the weight back
            // through the exact inverse. The old "1 - rawWeight" left a discontinuity on quick
            // A→B→A flips (rendering 0.84 as fading, then smoothstep(0.25)=0.16 as current):
            // the weight hole snapped the pose toward rest and back — a shield dip-and-raise.
            this.currentBlendProgress = isFirstEver ? 1.0F
                    : (resumedWeight >= 0.0F ? inverseSmoothstep(resumedWeight) : 0.0F);
        }

        if (this.currentBlendProgress < 1.0F) {
            if (this.currentBlendDurationMs > 0) {
                this.currentBlendProgress = Math.min(1.0F, this.currentBlendProgress + (float) deltaMs / this.currentBlendDurationMs);
            } else {
                this.currentBlendProgress = 1.0F;
            }
        }

        this.fading.removeIf(f -> {
            // Follow-through is for PLAY_ONCE only (see FadingLayer). Time dilation on top:
            // the clip advances scaled by its current weight — full speed the instant it's
            // displaced (velocity continuity), decelerating into a freeze as it fades.
            if (f.advance) {
                f.accumMs += (long) (deltaMs * f.playbackSpeed * f.renderWeight());
            }
            if (f.fadeDurationMs > 0) {
                f.fadeProgress = Math.min(1.0F, f.fadeProgress + (float) deltaMs / f.fadeDurationMs);
            } else {
                f.fadeProgress = 1.0F;
            }
            return f.renderWeight() <= 0.001F;
        });
    }

    public @NotNull List<AnimSample> collect(@NotNull MobAnimator<?> animator) {
        AnimSample current = null;
        float currentWeight = 0.0F;
        if (this.currentAnim != null) {
            try {
                Animation cur = animator.getByName(this.currentAnim);
                currentWeight = smoothstep(this.currentBlendProgress);
                current = new AnimSample((AnimationDefinition) cur.source().definition(),
                        cur.source().getAccumulatedTime(), currentWeight);
            } catch (Exception ignored) {
                // animation no longer registered — nothing to render this frame
            }
        }

        float fadingSum = 0.0F;
        List<AnimSample> fadingSamples = new ArrayList<>();
        for (FadingLayer f : this.fading) {
            try {
                Animation anim = animator.getByName(f.name);
                if (anim.source().isNoBlendAtEnd()) {
                    continue;
                }
                float w = f.renderWeight();
                if (w <= 0.001F) {
                    continue;
                }
                fadingSamples.add(new AnimSample((AnimationDefinition) anim.source().definition(), f.accumMs, w));
                fadingSum += w;
            } catch (Exception ignored) {
                // animation no longer registered — skip this layer
            }
        }

        List<AnimSample> instances = new ArrayList<>(fadingSamples.size() + 1);
        // Complementary fill: while a current clip ramps in, the fading stack is rescaled to
        // exactly the remaining 1 - currentWeight (relative proportions preserved). Independent
        // per-layer fade curves don't sum to 1 in interrupted chains (idle→walk→guard within a
        // few ticks), and the resulting weight hole bottoms out late in the blend — a visible
        // blip toward rest pose right before the transition settles. The clean A→B case is
        // untouched: there the stack already complements the ramp and scale is exactly 1. The
        // up-scale is capped so a nearly-dead pose can't be resurrected to fill a large gap —
        // past the cap the remainder correctly reads as rest pose (near-empty-layer fade-in).
        // With no current clip the stack just fades: the deficit toward rest IS the fade-out.
        if (current != null && fadingSum > 0.0F) {
            float scale = Math.min(1.5F, (1.0F - currentWeight) / fadingSum);
            for (AnimSample s : fadingSamples) {
                float w = s.weight() * scale;
                if (w > 0.001F) {
                    instances.add(new AnimSample(s.definition(), s.accumulatedMs(), w));
                }
            }
        } else {
            instances.addAll(fadingSamples);
        }
        if (current != null) {
            instances.add(current);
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

    /** Exact inverse of {@link #smoothstep} (closed form for the 3t²−2t³ cubic). */
    private static float inverseSmoothstep(float w) {
        w = Math.min(1.0F, Math.max(0.0F, w));
        return 0.5F - (float) Math.sin(Math.asin(1.0 - 2.0 * w) / 3.0);
    }
}
