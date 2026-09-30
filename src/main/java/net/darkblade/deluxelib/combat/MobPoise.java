package net.darkblade.deluxelib.combat;

/**
 * A mob's hit drains poise by its damage, not by what it holds: most mobs carry their weapon in the model,
 * not in the hand, so the weapon rule would count every one of them as a bare fist.
 */
public final class MobPoise {

    /** {@code amount × poisePerDamage}; 0 for a hit with no sensible damage. */
    public static float fromDamage(float amount, double poisePerDamage) {
        if (!(amount > 0.0F) || Float.isInfinite(amount)) {
            return 0.0F;
        }
        return (float) (amount * poisePerDamage);
    }

    private MobPoise() {
    }
}
