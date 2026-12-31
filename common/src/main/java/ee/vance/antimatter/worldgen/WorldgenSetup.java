package ee.vance.antimatter.worldgen;

import com.mojang.brigadier.CommandDispatcher;
import ee.vance.antimatter.core.Feature;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/** Server side wiring for the worldgen features: {@code /antimatter worldgen} (dedicated and integrated server). */
public final class WorldgenSetup {
    private WorldgenSetup() {
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(RegisterCommandsEvent.class, e -> register(e.getDispatcher()));
    }

    private static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("antimatter").then(Commands.literal("worldgen").executes(c -> {
            for (String l : new String[] {ParallelSteps.line(), AquiferFast.line(), WorldgenLean.line(), ee.vance.antimatter.chunks.PackFast.line(), RegionGate.line()}) {
                c.getSource().sendSuccess(() -> Component.literal(l), false);
            }
            if (Feature.WORLDGEN_DENSITY_REUSE.on()) {
                c.getSource().sendSuccess(() -> Component.literal(DensityPass.line()), false);
                return 7;
            }
            return 6;
        })));
    }
}
