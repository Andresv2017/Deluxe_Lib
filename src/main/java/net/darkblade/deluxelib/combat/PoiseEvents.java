package net.darkblade.deluxelib.combat;

import net.darkblade.deluxelib.DeluxeLib;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.jetbrains.annotations.NotNull;

/**
 * Wires the general poise path for every {@link Staggerable} without each mob overriding anything:
 * regen upkeep each tick, {@linkplain WeaponPoise poise damage} from unblocked hits,
 * and the staggered riposte multiplier. Also holds the {@code /deluxelib debug poise} toggle (the
 * bar itself is drawn client-side by {@code PoiseBarRenderer}).
 *
 * <p>Poise is applied on {@link LivingHurtEvent} (pre-armor) rather than {@code LivingDamageEvent}
 * (post-armor) so a mob's armor reduces its HP loss but <em>not</em> its stagger resistance — poise
 * is a separate defensive axis, Elden-Ring-style.
 *
 * <p>Guard-blocked hits are handled separately (in the guarding entity's {@code hurt()}) because a
 * successful block returns before {@code super.hurt()}, so no {@link LivingHurtEvent} fires for them
 * — which is exactly why there's no double counting between the two paths.
 */
@Mod.EventBusSubscriber(modid = DeluxeLib.ID)
public final class PoiseEvents {

    /** Debug toggle for the poise head bars. volatile: the command flips it on the server thread,
     * the client render thread reads it (same JVM in singleplayer, which is where debug is used). */
    private static volatile boolean debugBars = false;

    private PoiseEvents() {}

    public static void toggleDebugBars() { debugBars = !debugBars; }

    public static boolean isDebugBars() { return debugBars; }

    /** Poise regen + deferred-stagger firing, server-side. */
    @SubscribeEvent
    public static void onLivingTick(LivingEvent.@NotNull LivingTickEvent event) {
        if (!event.getEntity().level().isClientSide && event.getEntity() instanceof Staggerable st) {
            st.tickPoise();
        }
    }

    /**
     * Pre-armor hit handling for a {@link Staggerable}, in one pass:
     * <ol>
     *   <li>Riposte — if the stance is <em>already</em> broken, amplify this hit by the staggered
     *       multiplier. Read before applying poise so the hit that breaks the stance isn't itself
     *       amplified (the punish lands on the <em>next</em> hits, Elden-Ring-style).</li>
     *   <li>Poise — drain this hit's poise (by weapon for a player, by damage for a mob; see
     *       {@link WeaponPoise}), which may start a new stagger.</li>
     * </ol>
     */
    @SubscribeEvent
    public static void onLivingHurt(@NotNull LivingHurtEvent event) {
        if (event.getEntity().level().isClientSide) {
            return;
        }
        if (!(event.getEntity() instanceof Staggerable st)) {
            return;
        }
        // The hit's own damage, before the riposte below amplifies it: a mob's poise comes from it.
        float amount = event.getAmount();
        if (st.isStaggered()) {
            float mult = st.staggeredDamageMultiplier();
            if (mult != 1.0F) {
                event.setAmount(event.getAmount() * mult);
            }
        }
        float poise = WeaponPoise.forHit(event.getSource(), st, amount);
        if (poise > 0.0F) {
            st.applyPoiseDamage(poise, event.getSource());
        }
    }
}
