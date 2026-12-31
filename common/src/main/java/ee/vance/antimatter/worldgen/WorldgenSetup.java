package ee.vance.antimatter.worldgen;

import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.util.List;
import java.util.function.Supplier;

/** {@code /antimatter worldgen}: what the parts of the world generation did so far. */
public final class WorldgenSetup {
    /** One line per part, in the order of the generation. */
    private static final List<Supplier<String>> LINES = List.of(BiomeColumns::line, AquiferFast::line, ee.vance.antimatter.worldgen.surface.Columns::stats, RegionGate::line);

    private WorldgenSetup() {
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(RegisterCommandsEvent.class, e -> e.getDispatcher().register(Commands.literal("antimatter").then(Commands.literal("worldgen").executes(c -> {
            for (Supplier<String> l : LINES) {
                c.getSource().sendSuccess(() -> Component.literal(l.get()), false);
            }
            return LINES.size();
        }))));
    }
}
