package net.darkblade.deluxelib.debug;

import net.darkblade.deluxelib.DeluxeLib;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Game-bus (server) handlers that bound the lifetime of an installed {@link MotionLog}.
 *
 * <p>{@code ticksLeft} used to be decremented only inside {@link MotionLog#body}, which is only ever
 * called by {@code SmoothBodyRotationControl} through {@link MotionProbe}. A probe aimed at a mob
 * without that control — the common case with no {@code type} argument, since the command then picks
 * the nearest {@code Mob} and that is usually a vanilla cow — never reached the decrement: it never
 * printed {@code DLPROBEEND}, never printed the {@code rows == 0} diagnostic, and left
 * {@link MotionLog#installed} set for the rest of the JVM session, because {@code installed} is a
 * plain static — surviving even a return to the title screen. Every mob in every world loaded
 * afterwards then allocated a {@code Steer}/{@code Body} sample every tick for nothing.
 *
 * <p>The fix is the same shape {@code PossessionEvents} already uses to bound
 * {@code PossessionManager}: don't trust the mechanic's own path to always fire, bound it from
 * level/server lifecycle events instead.
 * <ul>
 *   <li>The budget is driven off the server tick, which fires once per tick regardless of which
 *       controls the watched entity has, instead of off the arrival of a {@code Body} sample.</li>
 *   <li>The watched entity leaving the level — death, discard, or chunk unload — ends the run early,
 *       the same event {@code PossessionEvents} uses for the same reason: chunk unload and shutdown
 *       route through {@code Entity.setRemoved} (which is {@code public final}) to {@code onRemoval},
 *       never through {@code remove(RemovalReason)}, so there is no other clean hook.</li>
 *   <li>Server stopping ends a still-installed probe so it does not survive into the next world
 *       loaded in the same JVM, since {@link MotionLog#installed} is {@code static} just like
 *       {@code PossessionManager}'s map.</li>
 * </ul>
 *
 * <p>Ported from the 26.1 branch, where the tick hook is {@code ServerTickEvent.Post}. Forge 1.20.1
 * has no split Pre/Post event, so the phase is checked by hand: without that check the budget would
 * be decremented twice per tick and every probe would run for half the ticks it was asked for.
 */
@Mod.EventBusSubscriber(modid = DeluxeLib.ID)
public final class MotionLogEvents {

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        MotionLog.tickBudget();
    }

    /**
     * The watched entity left the level. Server side only; {@link MotionLog#installed} does not
     * exist clientside.
     */
    @SubscribeEvent
    public static void onEntityLeaveLevel(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide()) {
            return;
        }
        MotionLog.stopIfWatching(event.getEntity().getId());
    }

    /** Quit-to-title / server shutdown. See the class javadoc for why this matters. */
    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        MotionLog.stop();
    }

    private MotionLogEvents() {}
}
