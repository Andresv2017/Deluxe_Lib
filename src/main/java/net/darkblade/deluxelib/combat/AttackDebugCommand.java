package net.darkblade.deluxelib.combat;

import net.darkblade.deluxelib.DeluxeLib;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.jetbrains.annotations.NotNull;

/**
 * Registers {@code /deluxelib debug hitboxes} — a hot toggle for the particle visualisation of
 * every active attack hitbox (the tool hit windows are tuned with) — and {@code /deluxelib debug
 * poise}, a hot toggle for a live poise bar floating over every {@link Staggerable} mob's head.
 * Requires op (permission level 2).
 */
@Mod.EventBusSubscriber(modid = DeluxeLib.ID)
public final class AttackDebugCommand {

    private AttackDebugCommand() {}

    @SubscribeEvent
    public static void onRegisterCommands(@NotNull RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("deluxelib")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("debug")
                        .then(Commands.literal("hitboxes")
                                .executes(ctx -> {
                                    AttackHitbox.toggleDebug();
                                    ctx.getSource().sendSuccess(() -> Component.literal(
                                            "Hitbox debug: " + (AttackHitbox.isDebugEnabled() ? "ON" : "OFF")), true);
                                    return 1;
                                }))
                        .then(Commands.literal("poise")
                                .executes(ctx -> {
                                    PoiseEvents.toggleDebugBars();
                                    ctx.getSource().sendSuccess(() -> Component.literal(
                                            "Poise bars: " + (PoiseEvents.isDebugBars() ? "ON" : "OFF")), true);
                                    return 1;
                                }))));
    }
}
