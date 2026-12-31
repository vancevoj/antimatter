package ee.vance.antimatter.replay;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import ee.vance.antimatter.core.Feature;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.util.List;

/** Client wiring: fallback anchor, block entity phase timing, the /antimatter replay command. */
public final class ReplayClient {
    /** CPU time from the end of the entity pass to the end of the block entity pass (loop, flushes, our draws). */
    public static long lastPhaseNs;
    private static long phaseStart;
    private static double emaPhaseMs;

    private ReplayClient() {
    }

    public static void init() {
        if (!Feature.REPLAY_BE.on()) {
            return;
        }
        NeoForge.EVENT_BUS.addListener(RenderLevelStageEvent.class, ReplayClient::stage);
    }

    private static void stage(RenderLevelStageEvent e) {
        RenderLevelStageEvent.Stage s = e.getStage();
        if (s == RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            phaseStart = System.nanoTime();
        } else if (s == RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) {
            // Fallback anchor: a no-op when the mixin anchor already ran this frame.
            Replay.anchorFallback();
            if (phaseStart != 0) {
                long now = System.nanoTime();
                lastPhaseNs = now - phaseStart;
                emaPhaseMs = emaPhaseMs * 0.95 + lastPhaseNs / 1e6 * 0.05;
                phaseStart = 0;
            }
        }
    }

    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("replay")
                .executes(c -> say(c, lines()))
                .then(Commands.literal("on").executes(c -> {
                    Replay.runtimeOn = true;
                    return say(c, List.of("Replay on (cache rebuilds from scratch)"));
                }))
                .then(Commands.literal("off").executes(c -> {
                    Replay.runtimeOn = false;
                    return say(c, List.of("Replay paused: every block entity renders the normal way"));
                }))
                .then(Commands.literal("clear").executes(c -> {
                    Replay.clearAll();
                    return say(c, List.of("Replay cache cleared"));
                }));
    }

    private static List<String> lines() {
        List<String> out = new java.util.ArrayList<>(Replay.stats());
        out.add(String.format("Block entity pass: %.3f ms per frame (CPU, render thread)", emaPhaseMs));
        return out;
    }

    private static int say(CommandContext<CommandSourceStack> c, List<String> lines) {
        for (String l : lines) {
            c.getSource().sendSystemMessage(Component.literal(l));
        }
        return 1;
    }
}
