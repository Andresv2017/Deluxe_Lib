package net.darkblade.deluxelib.entity.possession;

import net.darkblade.deluxelib.DeluxeLib;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Game-bus (server) handlers for the possession mechanic.
 *
 * <p>While a player is piloting a {@link Possessable}, their real body stands frozen and defenceless
 * on the ground, so we make it immune: any incoming damage has its final value zeroed. Damage is
 * resolved server-side, and {@link PossessionManager} is a server-side registry, so a single
 * {@code Pre} handler is enough — no client mirror needed.
 *
 * <p>Zeroing the amount (rather than cancelling an earlier event) still lets armour/enchant
 * reductions and knockback bookkeeping run their course; the entity simply loses no health.
 *
 * <p>The other handlers here exist because that immunity is dangerous when it outlives the session.
 * {@link PossessionManager} is populated by the {@link Possessable} implementation, and there is no
 * way to force an implementor to clear it on every ending path — and even a correct implementation
 * cannot catch every case from the entity itself, since chunk unload and shutdown route through
 * {@code Entity.setRemoved} (which is {@code public final}) to {@code onRemoval}, never through
 * {@code remove(RemovalReason)}. So the library clears entries itself on three level-owned events:
 * the possessed entity leaving the level, the pilot logging out, and the server stopping. None of
 * these replaces the implementor's own {@code end} calls; they bound the damage when one is missed.
 */
@Mod.EventBusSubscriber(modid = DeluxeLib.ID)
public final class PossessionEvents {

    // 26.1 uses LivingDamageEvent.Pre + setNewDamage. Forge 1.20.1 has no Pre/Post split, but its
    // LivingDamageEvent fires at the same point -- from LivingEntity#actuallyHurt, with armour and
    // enchantment reduction already applied -- so setAmount(0) here means exactly what setNewDamage(0)
    // means there. LivingHurtEvent would be the wrong one: it fires before reduction.
    @SubscribeEvent
    public static void onLivingDamage(LivingDamageEvent event) {
        if (event.getEntity() instanceof Player player && PossessionManager.isPossessing(player)) {
            event.setAmount(0.0F);
        }
    }

    /**
     * The possessed entity left the level — died, was discarded, or its chunk unloaded. Whoever was
     * piloting it has nothing left to pilot, so the session is over whether or not the
     * implementation noticed. Server side only; {@link PossessionManager} does not exist clientside.
     */
    @SubscribeEvent
    public static void onEntityLeaveLevel(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide) {
            return;
        }
        if (event.getEntity() instanceof Possessable possessable) {
            PossessionManager.endFor(possessable);
        }
    }

    /** A pilot disconnecting mid-session must not keep their entry: the map is keyed by UUID, so it
     * would still match them when they reconnect — into a body that then cannot be hurt. */
    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        PossessionManager.end(event.getEntity());
    }

    /** Quit-to-title / server shutdown. {@link PossessionManager} is {@code static}, so without this
     * an entry left by a mid-possession shutdown would follow the player into the next world loaded
     * in the same JVM and make them permanently invulnerable there. */
    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        PossessionManager.clear();
    }

    private PossessionEvents() {}
}
