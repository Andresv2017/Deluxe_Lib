package net.darkblade.deluxelib.client.model;

import lombok.experimental.UtilityClass;
import net.minecraft.client.model.HierarchicalModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

@OnlyIn(Dist.CLIENT)
@UtilityClass
public class ModelUtils {

    public void resetPoses(HierarchicalModel<?> model) {
        model.root().getAllParts().forEach(ModelPart::resetPose);
    }
}
