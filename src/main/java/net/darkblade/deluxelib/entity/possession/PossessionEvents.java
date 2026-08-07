package net.darkblade.deluxelib.entity.possession;

import net.darkblade.deluxelib.DeluxeLib;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.jetbrains.annotations.NotNull;

/**
 * Forge-bus (server) handlers for the possession mechanic.
 *
 * <p>While a player is piloting an arpy, their real body stands frozen and defenceless on the
 * ground, so we make it immune: any incoming damage has its final value zeroed. Damage is resolved
 * server-side and {@link PossessionManager} is a server-side registry, so one handler is enough —
 * no client mirror needed.
 *
 * <p>Hooked on {@link LivingDamageEvent} (post-armour) rather than {@code LivingHurtEvent}
 * (pre-armour) on purpose: armour/enchantment reductions and knockback bookkeeping still run their
 * course, the entity simply loses no health. It also keeps this out of the way of
 * {@code PoiseEvents}, which owns the {@code LivingHurtEvent} stage.
 */
@Mod.EventBusSubscriber(modid = DeluxeLib.ID)
public final class PossessionEvents {

    @SubscribeEvent
    public static void onLivingDamage(@NotNull LivingDamageEvent event) {
        if (event.getEntity() instanceof Player player && PossessionManager.isPossessing(player)) {
            event.setAmount(0.0F);
        }
    }

    private PossessionEvents() {}
}
