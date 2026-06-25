package net.darkblade.deluxelib.client.model;

import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.NonFinal;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.util.List;

@OnlyIn(Dist.CLIENT)
@Getter
@Setter
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public final class LegData {
    @NonNull
    List<ModelPart> partsChain;
    @NonNull
    ModelPart legPart;
    float weight;
    @NonFinal
    float currentYOffset = 0.0F;
}
