package net.darkblade.deluxelib.client.model;

import net.minecraft.client.model.geom.ModelPart;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;

/**
 * Turns one bone about the creature's own axes (its length, its vertical) instead of the bone's.
 *
 * <p>A bone's rotation is expressed in its parent's space, and in flight a bird's bones are
 * pitched every which way: the cormorant's head ancestors add up to about 130 degrees. Adding
 * to a bone's zRot to "roll the head" would turn it about an axis that points nowhere useful.
 * This takes the turn wanted in the model's root space and works out the bone's new angles,
 * exact for any pose and any angle.
 *
 * <p>It is what keeps the head level while the body banks, and lets the wings and tail trail
 * the roll. Typical use at the end of {@code setupAnim}, after the clips have posed the bones,
 * with {@code tilt = entity.flightTilt()} and angles in radians:
 * <pre>{@code
 * Quaternionf bodyFrame = PartLevelling.frameOf(root, body);
 * Quaternionf neckFrame = PartLevelling.frameOf(root, body, neck);
 * // The renderer rolls the whole model by -roll about its length; +share of it takes that back.
 * PartLevelling.turn(head, neckFrame, new Quaternionf().rotationZ(0.8F * roll).rotateY(look));
 * PartLevelling.turn(leftWing, bodyFrame, new Quaternionf().rotationZ(0.8F * rollLag));
 * PartLevelling.turn(tail, bodyFrame, new Quaternionf().rotationZ(1.5F * rollLag));
 * }</pre>
 * Both flips the renderer applies after {@code setupRotations} leave a turn about the length
 * axis as it is, so the roll's angle carries over to the model unchanged.
 */
public final class PartLevelling {
    private PartLevelling() {}

    /** A ModelPart's rotation: Minecraft applies xRot first, then yRot, then zRot. */
    public static Quaternionf rotationOf(float xRot, float yRot, float zRot) {
        return new Quaternionf().rotationZYX(zRot, yRot, xRot);
    }

    /**
     * The angles a part needs so that it ends up turned by {@code rootTurn}, a rotation given
     * in the model's root space, on top of the pose it has now.
     *
     * @param ancestors the combined rotation of every bone above the part, root first
     * @return the part's new {xRot, yRot, zRot}
     */
    public static Vector3f turnInRootSpace(Quaternionfc ancestors, float xRot, float yRot, float zRot,
                                           Quaternionfc rootTurn) {
        // world = ancestors * part. Wanted: rootTurn * ancestors * part, which is
        // ancestors * (ancestors^-1 * rootTurn * ancestors) * part.
        Quaternionf turned = new Quaternionf(ancestors).conjugate()
                .mul(rootTurn)
                .mul(ancestors)
                .mul(rotationOf(xRot, yRot, zRot));
        return anglesOf(turned);
    }

    /** The combined rotation of {@code chain}, root first: the ancestors to pass for the next bone down. */
    @OnlyIn(Dist.CLIENT)
    public static Quaternionf frameOf(ModelPart... chain) {
        Quaternionf frame = new Quaternionf();
        for (ModelPart part : chain) {
            frame.mul(rotationOf(part.xRot, part.yRot, part.zRot));
        }
        return frame;
    }

    /** Applies {@link #turnInRootSpace} to {@code part}'s own angles. */
    @OnlyIn(Dist.CLIENT)
    public static void turn(ModelPart part, Quaternionfc ancestors, Quaternionfc rootTurn) {
        Vector3f angles = turnInRootSpace(ancestors, part.xRot, part.yRot, part.zRot, rootTurn);
        part.xRot = angles.x;
        part.yRot = angles.y;
        part.zRot = angles.z;
    }

    /**
     * The {xRot, yRot, zRot} of a rotation, the inverse of {@link #rotationOf}. Worked out
     * from where the rotation sends the axes: JOML 1.10.5's own getEulerAnglesZYX, the
     * version the game ships, does not give back the angles rotationZYX was built from.
     */
    static Vector3f anglesOf(Quaternionfc rotation) {
        Vector3f x = rotation.transform(new Vector3f(1.0F, 0.0F, 0.0F));
        Vector3f y = rotation.transform(new Vector3f(0.0F, 1.0F, 0.0F));
        Vector3f z = rotation.transform(new Vector3f(0.0F, 0.0F, 1.0F));
        float yRot = (float) Math.asin(Math.max(-1.0F, Math.min(1.0F, -x.z)));
        float zRot = (float) Math.atan2(x.y, x.x);
        float xRot = (float) Math.atan2(y.z, z.z);
        return new Vector3f(xRot, yRot, zRot);
    }
}
