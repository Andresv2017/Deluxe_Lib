package net.darkblade.deluxelib.client.anim;

import lombok.experimental.UtilityClass;
import net.minecraft.client.animation.AnimationChannel;
import net.minecraft.client.animation.AnimationDefinition;
import net.minecraft.client.animation.Keyframe;
import net.minecraft.client.model.HierarchicalModel;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.NotNull;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@UtilityClass
@OnlyIn(Dist.CLIENT)
public class KeyframeBlender {
    public void blend(@NotNull HierarchicalModel<?> model, @NotNull List<AnimSample> instances) {
        float totalWeight = (float) instances.stream().mapToDouble(AnimSample::weight).sum();
        if (totalWeight <= 0.0F) {
            return;
        }
        Map<String, Map<AnimationChannel.Target, Vector3f>> accumMap = new HashMap<>();
        // Only normalize DOWN. A deficit (total < 1) must stay a deficit: targets apply as
        // additive offsets over the base pose, so partial weight is what makes a clip fade
        // in from / out to the rest pose on a layer with nothing else playing. Scaling a
        // lone 0.05-weight sample back up to 1.0 turns every such fade into a snap.
        float invTotal = totalWeight > 1.0F ? 1.0F / totalWeight : 1.0F;
        for (AnimSample ins : instances) {
            processDefinition(ins, invTotal, accumMap);
        }
        accumMap.forEach((boneName, targets) -> {
            model.getAnyDescendantWithName(boneName).ifPresent(part -> {
                targets.forEach((target, vector) -> target.apply(part, vector));
            });
        });
    }

    private void processDefinition(@NotNull AnimSample ins, float invTotal, @NotNull Map<String, Map<AnimationChannel.Target, Vector3f>> accumMap) {
        float weight = ins.weight() * invTotal;
        ins.definition().boneAnimations().forEach((bone, channels) -> {
            var targets = accumMap.computeIfAbsent(bone, k -> new HashMap<>());
            for (AnimationChannel channel : channels) {
                Vector3f vec = interpolate(channel, ins.definition(), ins.accumulatedMs());
                targets.computeIfAbsent(channel.target(), t -> new Vector3f()).add(vec.mul(weight));
            }
        });
    }

    private @NotNull Vector3f interpolate(@NotNull AnimationChannel channel, @NotNull AnimationDefinition definition, long accumMs) {
        Keyframe[] frames = channel.keyframes();
        float time = accumMs / 1000.0F;
        if (definition.looping()) {
            time %= definition.lengthInSeconds();
        }
        float finalTime = time;
        int i = Math.max(0, Mth.binarySearch(0, frames.length, idx -> finalTime <= frames[idx].timestamp()) - 1);
        int j = Math.min(frames.length - 1, i + 1);
        float alpha = (j != i) ? Mth.clamp((time - frames[i].timestamp()) / (frames[j].timestamp() - frames[i].timestamp()), 0.0F, 1.0F) : 0.0F;
        return frames[i].interpolation().apply(new Vector3f(), alpha, frames, i, j, 1.0F);
    }
}
