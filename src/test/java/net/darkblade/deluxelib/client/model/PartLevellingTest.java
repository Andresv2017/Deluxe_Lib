package net.darkblade.deluxelib.client.model;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PartLevellingTest {
    private static final float DEG = (float) (Math.PI / 180.0D);

    /** Asserts two rotations turn the three axes to the same places. */
    private static void assertSameRotation(Quaternionf expected, Quaternionf actual) {
        for (Vector3f axis : new Vector3f[]{new Vector3f(1, 0, 0), new Vector3f(0, 1, 0), new Vector3f(0, 0, 1)}) {
            Vector3f want = expected.transform(new Vector3f(axis));
            Vector3f got = actual.transform(new Vector3f(axis));
            assertEquals(want.x, got.x, 1.0E-4F);
            assertEquals(want.y, got.y, 1.0E-4F);
            assertEquals(want.z, got.z, 1.0E-4F);
        }
    }

    private static Quaternionf of(Vector3f angles) {
        return PartLevelling.rotationOf(angles.x, angles.y, angles.z);
    }

    @Test
    void cancelsAWholeBodyRollSoTheHeadStaysLevel() {
        // The head in flight: its ancestors add up to 131 degrees of pitch, itself 50.
        Quaternionf ancestors = PartLevelling.rotationOf(131 * DEG, 0, 0);
        Quaternionf head = PartLevelling.rotationOf(50 * DEG, 0, 0);
        Quaternionf bodyRoll = new Quaternionf().rotationZ(-30 * DEG);

        Vector3f levelled = PartLevelling.turnInRootSpace(ancestors, 50 * DEG, 0, 0,
                new Quaternionf().rotationZ(30 * DEG));

        Quaternionf withoutRoll = new Quaternionf(ancestors).mul(head);
        Quaternionf rolledAndLevelled = new Quaternionf(bodyRoll).mul(ancestors).mul(of(levelled));
        assertSameRotation(withoutRoll, rolledAndLevelled);
    }

    @Test
    void turnsAboutTheBirdsVerticalWhateverThePitchOfItsAncestors() {
        Quaternionf ancestors = PartLevelling.rotationOf(131 * DEG, 0, 0);
        Quaternionf head = PartLevelling.rotationOf(50 * DEG, 0, 0);
        Quaternionf look = new Quaternionf().rotationY(20 * DEG);

        Vector3f turned = PartLevelling.turnInRootSpace(ancestors, 50 * DEG, 0, 0, look);

        Quaternionf expected = new Quaternionf(look).mul(ancestors).mul(head);
        assertSameRotation(expected, new Quaternionf(ancestors).mul(of(turned)));
    }

    @Test
    void keepsWhatTheAnimationAlreadyGaveThePart() {
        // A wing mid-flap, with rotation on the three axes.
        Quaternionf ancestors = PartLevelling.rotationOf(90 * DEG, 0, 2 * DEG);
        Quaternionf wing = PartLevelling.rotationOf(-20 * DEG, 40 * DEG, 35 * DEG);
        Quaternionf lag = new Quaternionf().rotationZ(8 * DEG);

        Vector3f turned = PartLevelling.turnInRootSpace(ancestors, -20 * DEG, 40 * DEG, 35 * DEG, lag);

        Quaternionf expected = new Quaternionf(lag).mul(ancestors).mul(wing);
        assertSameRotation(expected, new Quaternionf(ancestors).mul(of(turned)));
    }

    @Test
    void noTurnLeavesThePartAsItWas() {
        Vector3f same = PartLevelling.turnInRootSpace(PartLevelling.rotationOf(1.2F, 0, 0),
                0.5F, 0.3F, -0.2F, new Quaternionf());
        assertEquals(0.5F, same.x, 1.0E-4F);
        assertEquals(0.3F, same.y, 1.0E-4F);
        assertEquals(-0.2F, same.z, 1.0E-4F);
    }
}
