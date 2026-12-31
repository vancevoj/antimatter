package ee.vance.antimatter.sim;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Wiring for the simulation features of the integrated server (singleplayer and games opened to LAN).
 * {@code /antimatter sim} is one of its commands: the client's own {@code /antimatter} tree has no {@code sim} child, so
 * NeoForge passes it on.
 */
public final class SimSetup {
    private static final List<Supplier<List<String>>> EXTRA = new ArrayList<>();

    private SimSetup() {
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, ServerTickEvent.Pre.class, e -> SimStats.tickStart());
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, ServerTickEvent.Post.class, e -> SimStats.tickEnd());
        NeoForge.EVENT_BUS.addListener(ServerStartedEvent.class, e -> {
            SimStats.reset();
            SimStats.hookGc();
        });
        NeoForge.EVENT_BUS.addListener(ServerStoppedEvent.class, e -> {
            SimStats.reset();
            BeDispatch.clear();
        });
        addLines(BeDispatch::lines);
        addLines(() -> List.of(InsideBlocks.stats(), SectionMask.stats(), PoiWalk.stats(), TickRest.stats(), EagerSave.stats()));
        NeoForge.EVENT_BUS.addListener(RegisterCommandsEvent.class, e -> register(e.getDispatcher()));
    }

    /** Other sim parts add their status lines here. */
    public static void addLines(Supplier<List<String>> lines) {
        EXTRA.add(lines);
    }

    static List<String> extraLines() {
        List<String> out = new ArrayList<>();
        for (Supplier<List<String>> s : EXTRA) {
            out.addAll(s.get());
        }
        return out;
    }

    private static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("antimatter")
                .then(Commands.literal("sim").executes(SimSetup::show)
                        .then(Commands.literal("reset").requires(Commands.hasPermission(net.minecraft.commands.CommandPermissionLevels.LEVEL_GAMEMASTERS)).executes(c -> {
                            SimStats.reset();
                            return say(c, List.of("sim stats reset"));
                        }))));
    }

    private static int show(CommandContext<CommandSourceStack> c) {
        return say(c, SimStats.lines());
    }

    private static int say(CommandContext<CommandSourceStack> c, List<String> lines) {
        for (String l : lines) {
            c.getSource().sendSuccess(() -> Component.literal(l), false);
        }
        return lines.size();
    }
}
