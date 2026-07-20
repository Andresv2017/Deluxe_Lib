package net.darkblade.deluxelib.client.anim;

import net.minecraft.client.animation.AnimationChannel;
import net.minecraft.client.animation.AnimationDefinition;
import net.minecraft.client.animation.Keyframe;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.NotNull;
import org.joml.Vector3f;

import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Function;

/**
 * Applies a Blockbench-exported {@link AnimationDefinition} to the real player/humanoid model, so
 * rider poses (or any player pose) can be authored entirely in Blockbench and pasted into code
 * unchanged — no hand-translating angles into {@code model.rightArm.xRot = ...}.
 *
 * <p><b>Authoring workflow:</b> pose the player replica rig in Blockbench (bones named
 * {@code torso}, {@code head}, {@code right_arm}, {@code left_arm}, {@code right_leg},
 * {@code left_leg} — pivots matching the vanilla player: torso/head at (0,24/16...), arms at
 * ±5,22, legs at ±2,12), export "for Minecraft 1.19+ with Mojang mappings", paste the resulting
 * {@code AnimationDefinition} class into your mod, and call {@link #applyStatic} from an
 * {@code IRiderPoseHandler.applyRiderPose}. The rig model class itself is never needed at
 * runtime — only the {@code AnimationDefinition}.
 *
 * <p><b>Semantics</b> (chosen to reproduce the Blockbench preview exactly): for each bone the
 * definition animates, every channel type it authors (rotation / position) is first reset to the
 * part's bind pose and then the sampled keyframe value is added — i.e. authored channels REPLACE
 * whatever vanilla's {@code setupAnim} computed (walk swing, the vanilla riding crouch, ...).
 * Channels the definition does NOT author keep vanilla behavior — e.g. a bone with only a
 * position channel on {@code head} moves the head with the pose while head look (rotation)
 * keeps working.
 */
@OnlyIn(Dist.CLIENT)
public final class HumanoidPoseApplier {

    /** Blockbench rig bone name → the vanilla humanoid part it drives. */
    private static final Map<String, Function<HumanoidModel<?>, ModelPart>> BONES = Map.of(
            "torso", model -> model.body,
            "body", model -> model.body,
            "head", model -> model.head,
            "right_arm", model -> model.rightArm,
            "left_arm", model -> model.leftArm,
            "right_leg", model -> model.rightLeg,
            "left_leg", model -> model.leftLeg
    );

    /** The definition last applied to a given model instance, so {@link #clearIfNeeded} knows which
     * bones/channels to un-apply once that model stops receiving a pose. Keyed by model instance
     * (not entity) because a single {@code HumanoidModel} is reused across every humanoid an
     * {@code EntityRenderer} draws — the state that needs cleaning up lives on that shared object,
     * not on any one entity. */
    private static final Map<HumanoidModel<?>, AnimationDefinition> ACTIVE = new WeakHashMap<>();

    /** Applies a static pose: the definition sampled at t=0 (a 0-length single-keyframe export). */
    public static void applyStatic(@NotNull AnimationDefinition definition, @NotNull HumanoidModel<?> model) {
        apply(definition, model, 0.0F);
    }

    /**
     * Applies the definition sampled at {@code seconds} — use a running time (e.g.
     * {@code (rider.tickCount + partialTick) / 20F}) with a looping definition for an animated
     * rider pose.
     */
    public static void apply(@NotNull AnimationDefinition definition, @NotNull HumanoidModel<?> model, float seconds) {
        float length = definition.lengthInSeconds();
        float time = definition.looping() && length > 0.0F ? seconds % length : Math.min(seconds, length);
        Vector3f sample = new Vector3f();
        boolean touchedHead = false;

        for (Map.Entry<String, List<AnimationChannel>> entry : definition.boneAnimations().entrySet()) {
            Function<HumanoidModel<?>, ModelPart> resolver = BONES.get(entry.getKey());
            if (resolver == null) {
                continue;
            }
            ModelPart part = resolver.apply(model);
            touchedHead |= part == model.head;

            PartPose initial = part.getInitialPose();
            for (AnimationChannel channel : entry.getValue()) {
                if (channel.target() == AnimationChannel.Targets.POSITION) {
                    part.x = initial.x;
                    part.y = initial.y;
                    part.z = initial.z;
                } else if (channel.target() == AnimationChannel.Targets.ROTATION) {
                    part.xRot = initial.xRot;
                    part.yRot = initial.yRot;
                    part.zRot = initial.zRot;
                }
            }

            for (AnimationChannel channel : entry.getValue()) {
                Keyframe[] frames = channel.keyframes();
                int from = Math.max(0, Mth.binarySearch(0, frames.length, idx -> time <= frames[idx].timestamp()) - 1);
                int to = Math.min(frames.length - 1, from + 1);
                Keyframe start = frames[from];
                Keyframe end = frames[to];
                float local = time - start.timestamp();
                float delta = to != from ? Mth.clamp(local / (end.timestamp() - start.timestamp()), 0.0F, 1.0F) : 0.0F;
                end.interpolation().apply(sample, delta, frames, from, to, 1.0F);
                channel.target().apply(part, sample);
            }
        }

        // HumanoidModel.setupAnim syncs hat from head BEFORE our TAIL injection runs, so re-sync
        // it whenever the pose moved the head or the hat layer lags a frame behind.
        if (touchedHead) {
            model.hat.copyFrom(model.head);
        }

        ACTIVE.put(model, definition);
    }

    /**
     * Un-applies whatever pose was last applied to {@code model}, if any — a one-shot reset back to
     * bind pose for exactly the bones/channels that pose touched. Call this for every humanoid that
     * does NOT have an active rider pose this frame (see {@code RiderRenderEvents.onRiderPose}).
     *
     * <p>Needed because {@link #apply} only runs while a pose actively applies: most bones vanilla's
     * own {@code setupAnim} recomputes from scratch every call regardless (arm/leg rotation, limb
     * swing, ...), so those self-heal the instant the pose stops. But a couple of fields — notably
     * torso/head POSITION — vanilla's {@code setupAnim} never touches at all outside our injection,
     * so without this, whatever offset the last active pose left there stays stuck on the model
     * forever (visible as a permanently deformed player after dismounting).
     */
    public static void clearIfNeeded(@NotNull HumanoidModel<?> model) {
        AnimationDefinition definition = ACTIVE.remove(model);
        if (definition == null) {
            return;
        }
        boolean touchedHead = false;
        for (Map.Entry<String, List<AnimationChannel>> entry : definition.boneAnimations().entrySet()) {
            Function<HumanoidModel<?>, ModelPart> resolver = BONES.get(entry.getKey());
            if (resolver == null) {
                continue;
            }
            ModelPart part = resolver.apply(model);
            touchedHead |= part == model.head;

            PartPose initial = part.getInitialPose();
            for (AnimationChannel channel : entry.getValue()) {
                if (channel.target() == AnimationChannel.Targets.POSITION) {
                    part.x = initial.x;
                    part.y = initial.y;
                    part.z = initial.z;
                } else if (channel.target() == AnimationChannel.Targets.ROTATION) {
                    part.xRot = initial.xRot;
                    part.yRot = initial.yRot;
                    part.zRot = initial.zRot;
                }
            }
        }
        if (touchedHead) {
            model.hat.copyFrom(model.head);
        }
    }

    private HumanoidPoseApplier() {}
}
