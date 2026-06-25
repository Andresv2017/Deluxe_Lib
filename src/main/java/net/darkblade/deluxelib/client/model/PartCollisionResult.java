package net.darkblade.deluxelib.client.model;

import lombok.AccessLevel;
import lombok.Data;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

@Data
@Getter
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class PartCollisionResult {
    float dist;
    Vec3 hitPos;
    Direction hitFace;
    ModelPart part;

    public float getHitPosX() {
        return (float) this.hitPos.x();
    }

    public float getHitPosY() {
        return (float) this.hitPos.y();
    }

    public float getHitPosZ() {
        return (float) this.hitPos.z();
    }
}
