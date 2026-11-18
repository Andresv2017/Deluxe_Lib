package net.darkblade.deluxelib.command;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.darkblade.deluxelib.DeluxeLib;
import net.darkblade.deluxelib.block.StatueConfig;
import net.darkblade.deluxelib.block.StatueRegistry;
import net.darkblade.deluxelib.block.StatueTuner;
import net.darkblade.deluxelib.client.render.ItemDisplayTuner;
import net.darkblade.deluxelib.client.render.RiderPoseTuner;
import net.darkblade.deluxelib.combat.AttackHitbox;
import net.darkblade.deluxelib.combat.PoiseEvents;
import net.darkblade.deluxelib.combat.Staggerable;
import net.darkblade.deluxelib.debug.MotionLog;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.ResourceArgument;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Item;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.client.event.RegisterClientCommandsEvent;
import net.minecraftforge.event.RegisterCommandsEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.List;
import java.util.Locale;

/**
 * Every {@code /deluxelib debug ...} subcommand, in one place, split across the two dispatchers they
 * actually register on:
 * <ul>
 *   <li>{@link #onRegisterCommands} — the SERVER dispatcher ({@code hitboxes} and {@code poise},
 *       toggles on {@link AttackHitbox}/{@link PoiseEvents}, plus {@code poise get} to read a mob's
 *       poise), gated to operators.</li>
 *   <li>{@link Client#onRegisterClientCommands} — the CLIENT-only dispatcher ({@code statuetune}, {@code tiltprobe},
 *       {@code riderpose}, {@code itempose}), unrestricted since each only affects local
 *       rendering/camera and is a no-op for anyone else.</li>
 * </ul>
 * These are genuinely two separate command trees (a dedicated server never sees the client one), so
 * splitting them across a plain top-level handler and a {@code Dist.CLIENT}-gated nested class — the
 * same pattern {@code RiderRenderEvents.ModEvents} already uses — keeps both loadable on either side
 * without restricting the whole file to one distribution.
 *
 * <p>The actual toggle/tuner state stays where it always lived ({@link AttackHitbox},
 * {@link PoiseEvents}, {@link StatueTuner}, {@link RiderPoseTuner},
 * the tuners themselves) — this class only owns the command tree wiring.
 */
@Mod.EventBusSubscriber(modid = DeluxeLib.ID)
public final class DeluxeCommands {

    @SubscribeEvent
    public static void onRegisterCommands(@NotNull RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("deluxelib")
                .requires(source -> source.hasPermission(Commands.LEVEL_GAMEMASTERS))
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
                                })
                                .then(Commands.literal("get")
                                        .then(Commands.argument("targets", EntityArgument.entities())
                                                .executes(ctx -> reportPoise(ctx.getSource(),
                                                        EntityArgument.getEntities(ctx, "targets"))))))
                        .then(Commands.literal("probe")
                                .then(Commands.literal("stop")
                                        .executes(ctx -> {
                                            if (MotionLog.stop()) {
                                                ctx.getSource().sendSuccess(
                                                        () -> Component.literal("Motion probe off."), false);
                                                return 1;
                                            }
                                            ctx.getSource().sendFailure(
                                                    Component.literal("No motion probe running."));
                                            return 0;
                                        }))
                                .then(Commands.argument("ticks", IntegerArgumentType.integer(20, 24000))
                                        .executes(ctx -> startProbe(ctx.getSource(),
                                                IntegerArgumentType.getInteger(ctx, "ticks"), null))
                                        .then(Commands.argument("type",
                                                        ResourceArgument.resource(event.getBuildContext(), Registries.ENTITY_TYPE))
                                                .executes(ctx -> startProbe(ctx.getSource(),
                                                        IntegerArgumentType.getInteger(ctx, "ticks"),
                                                        ResourceArgument.getSummonableEntityType(ctx, "type").value())))))));
    }

    /** One line per selected entity that has poise: "name: current / max". */
    private static int reportPoise(CommandSourceStack source, Collection<? extends Entity> targets) {
        int reported = 0;
        for (Entity entity : targets) {
            if (entity instanceof Staggerable staggerable) {
                String line = String.format(Locale.ROOT, "%s: %.1f / %.1f", entity.getName().getString(),
                        staggerable.poise().current(), staggerable.maxPoise());
                source.sendSuccess(() -> Component.literal(line), false);
                reported++;
            }
        }
        if (reported == 0) {
            source.sendFailure(Component.literal("None of the selected entities has poise."));
        }
        return reported;
    }

    /** Radio de búsqueda del mob a medir, en bloques. */
    private static final double PROBE_RANGE = 48.0D;

    /**
     * Instala el probe sobre el mob más cercano, opcionalmente filtrando por tipo.
     *
     * <p>No se comprueba si la entidad usa los controles de DeluxeLib: no hay forma limpia de
     * saberlo ({@code bodyRotationControl} no tiene getter público) y tampoco hace falta, porque
     * el formateador tolera media muestra. Si resulta que no los usa, la corrida termina con
     * {@code DLPROBEEND;sin filas} y eso es la respuesta.</p>
     */
    private static int startProbe(CommandSourceStack source, int ticks,
                                  @Nullable EntityType<?> type) {
        Vec3 origin = source.getPosition();
        List<Mob> nearby = source.getLevel().getEntitiesOfClass(Mob.class,
                AABB.ofSize(origin, PROBE_RANGE * 2, PROBE_RANGE * 2, PROBE_RANGE * 2),
                mob -> mob.isAlive() && (type == null || mob.getType() == type));

        if (nearby.isEmpty()) {
            source.sendFailure(Component.literal(
                    "No matching mob within " + (int) PROBE_RANGE + " blocks."));
            return 0;
        }

        Mob closest = nearby.get(0);
        double best = closest.distanceToSqr(origin);
        for (Mob candidate : nearby) {
            double distance = candidate.distanceToSqr(origin);
            if (distance < best) {
                best = distance;
                closest = candidate;
            }
        }

        int watched = MotionLog.start(closest, ticks);
        source.sendSuccess(() -> Component.literal(
                "Motion probe on for #" + watched + " for " + ticks
                        + " ticks. Look for DLPROBE lines in the console."), false);
        return watched;
    }

    private DeluxeCommands() {}

    /** Client-only subcommands — see the class javadoc for why these live in a nested
     * {@code Dist.CLIENT} class instead of the outer one. */
    @Mod.EventBusSubscriber(modid = DeluxeLib.ID, value = Dist.CLIENT)
    public static final class Client {

        @SubscribeEvent
        public static void onRegisterClientCommands(@NotNull RegisterClientCommandsEvent event) {
            // Un literal por estatua registrada. Qué estatua tunear siempre se nombra explícitamente:
            // no hay execute pelado. Este evento dispara al entrar a un mundo, mucho después del
            // FMLClientSetupEvent donde se puebla StatueRegistry.
            //
            // El literal sale del path del StatueType.id() y no de StatueConfig.name(): name() está
            // documentado como etiqueta de chat, no clave de registro, así que dos estatuas podrían
            // compartirlo — y Brigadier fusiona literales hermanos con el mismo nombre, dejando que
            // gane el último executes y volviendo la otra estatua intuneable sin aviso. El id() es
            // único por construcción (StatueRegistry.register tira si se repite). Para el búho el
            // literal sigue siendo "owl".
            LiteralArgumentBuilder<CommandSourceStack> statueTune = Commands.literal("statuetune");
            for (StatueRegistry.Entry entry : StatueRegistry.entries()) {
                StatueConfig config = entry.config();
                statueTune = statueTune.then(Commands.literal(entry.type().id().getPath()).executes(ctx -> {
                    StatueTuner.setTarget(config);
                    boolean enabled = StatueTuner.toggle();
                    ctx.getSource().sendSuccess(() -> StatueTuner.helpMessage(enabled), false);
                    return 1;
                }));
            }
            statueTune = statueTune.then(Commands.literal("reset").executes(ctx -> {
                StatueTuner.reset();
                ctx.getSource().sendSuccess(
                        () -> Component.literal("[statuetune] back to the compiled values"), false);
                return 1;
            }));

            event.getDispatcher().register(Commands.literal("deluxelib")
                    .then(Commands.literal("debug")
                            .then(statueTune)
                            .then(Commands.literal("tiltprobe")
                                    // Ridden, else aimed at, else nearest flying creature; again to stop.
                                    .executes(ctx -> {
                                        Component feedback = net.darkblade.deluxelib.client.render.FlightTiltProbe.toggle(null);
                                        ctx.getSource().sendSuccess(() -> feedback, false);
                                        return 1;
                                    })
                                    .then(Commands.argument("entity", ResourceArgument.resource(event.getBuildContext(), Registries.ENTITY_TYPE))
                                            .executes(ctx -> {
                                                EntityType<?> type = ResourceArgument.getEntityType(ctx, "entity").value();
                                                Component feedback = net.darkblade.deluxelib.client.render.FlightTiltProbe.toggle(type);
                                                ctx.getSource().sendSuccess(() -> feedback, false);
                                                return 1;
                                            })))
                            .then(Commands.literal("riderpose")
                                    // No bare execute: which mob's rider seat to tune must always be
                                    // named explicitly, so a session never bleeds onto a different mob.
                                    .then(Commands.argument("entity", ResourceArgument.resource(event.getBuildContext(), Registries.ENTITY_TYPE))
                                            .executes(ctx -> {
                                                // This branch's RiderPoseTuner is global: it tunes the local
                                                // player's rider pose and has no per-entity targeting, which
                                                // 26.1 added. The argument is still required so the command
                                                // shape matches, and is echoed back so it is not silently eaten.
                                                EntityType<?> type = ResourceArgument.getEntityType(ctx, "entity").value();
                                                boolean enabled = RiderPoseTuner.toggle();
                                                ctx.getSource().sendSuccess(() -> Component.literal(
                                                        "[riderpose] tuner is global on this branch; " + type.getDescriptionId()
                                                                + " is not targeted individually"), false);
                                                ctx.getSource().sendSuccess(() -> RiderPoseTuner.helpMessage(enabled), false);
                                                return 1;
                                            }))
                                    .then(Commands.literal("reset").executes(ctx -> {
                                        RiderPoseTuner.reset();
                                        ctx.getSource().sendSuccess(() -> Component.literal("[riderpose] offsets reset"), false);
                                        return 1;
                                    })))
                            .then(Commands.literal("itempose")
                                    // No bare execute: which item to tune must always be named explicitly.
                                    .then(Commands.argument("item", ResourceArgument.resource(event.getBuildContext(), Registries.ITEM))
                                            .executes(ctx -> {
                                                Item item = ResourceArgument.getResource(ctx, "item", Registries.ITEM).value();
                                                ItemDisplayTuner.setTarget(item);
                                                boolean enabled = ItemDisplayTuner.toggle();
                                                ctx.getSource().sendSuccess(() -> ItemDisplayTuner.helpMessage(enabled), false);
                                                return 1;
                                            }))
                                    .then(Commands.literal("all").executes(ctx -> {
                                        ItemDisplayTuner.setTarget(null);
                                        if (!ItemDisplayTuner.isActive()) {
                                            ItemDisplayTuner.toggle();
                                        }
                                        ctx.getSource().sendSuccess(() -> ItemDisplayTuner.helpMessage(true), false);
                                        return 1;
                                    }))
                                    .then(Commands.literal("reset").executes(ctx -> {
                                        ItemDisplayTuner.resetCurrent();
                                        ctx.getSource().sendSuccess(
                                                () -> Component.literal("[itempose] current context reset"), false);
                                        return 1;
                                    })))));
        }

        private Client() {}
    }
}
