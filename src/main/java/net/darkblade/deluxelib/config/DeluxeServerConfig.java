package net.darkblade.deluxelib.config;

import net.minecraftforge.common.ForgeConfigSpec;

/**
 * Per-world settings of the library itself, in {@code saves/<world>/serverconfig/deluxelib-server.toml}.
 * A modpack ships its own values in {@code defaultconfigs/deluxelib-server.toml}.
 */
public final class DeluxeServerConfig {

    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.DoubleValue MOB_POISE_PER_DAMAGE;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();
        b.push("poise");
        MOB_POISE_PER_DAMAGE = b.comment("Poise a mob's hit drains per point of damage. A blocked hit drains half.",
                        "0 = mobs never drain poise. A player's hit keeps its weapon-based poise.",
                        "Takes effect immediately.")
                .defineInRange("mob_poise_per_damage", 1.0, 0.0, 10.0);
        b.pop();
        SPEC = b.build();
    }

    /** The value, or its default before a world is open: {@code ConfigValue#get} throws until then. */
    public static double mobPoisePerDamage() {
        return SPEC.isLoaded() ? MOB_POISE_PER_DAMAGE.get() : MOB_POISE_PER_DAMAGE.getDefault();
    }

    private DeluxeServerConfig() {
    }
}
