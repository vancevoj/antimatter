package rip.antimatter.fabric;

import rip.antimatter.core.Feature;
import rip.antimatter.core.Solo;
import rip.antimatter.plain.Plain;
import rip.antimatter.start.Start;
import rip.antimatter.start.StartAhead;
import rip.antimatter.start.StartLater;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.entrypoint.EntrypointContainer;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;

import java.util.List;

/** The very first moment. No class of the game may be loaded here: other mods add their patches in this step too, and those come too late for what is there already. */
public final class PreLaunch implements PreLaunchEntrypoint {
    @Override
    public void onPreLaunch() {
        rip.antimatter.boot.BootClock.mark("main");
        if (last()) start();
        else StartLater.set(PreLaunch::start);
    }

    /** No other mod has something to do in this step after us. The window needs classes of the game, and a mod that adds its patches here, as Essential does, is shut out once the first of them is loaded. */
    private static boolean last() {
        boolean after = false;
        for (EntrypointContainer<PreLaunchEntrypoint> e : FabricLoader.getInstance().getEntrypointContainers("preLaunch", PreLaunchEntrypoint.class)) {
            if (e.getProvider().getMetadata().getId().equals("antimatter")) after = true;
            else if (after) return false;
        }
        return true;
    }

    /** The window opens here, before the game's own main method: with the title when Antimatter is alone, else with the logo until the other mods are ready. */
    private static void start() {
        // Ixeris draws in a thread of its own and claims the game's drawing for it; our window has claimed it for this one
        if (!Feature.BOOT_INSTANT.on() || FabricLoader.getInstance().isModLoaded("ixeris")) {
            StartAhead.forget(FabricLoader.getInstance().getConfigDir());
            return;
        }
        boolean alone = Solo.alone();
        String version = FabricLoader.getInstance().getModContainer("minecraft").orElseThrow().getMetadata().getVersion().getFriendlyString();
        Start.begin(new Start.Plan(FabricLoader.getInstance().getLaunchArguments(false), FabricLoader.getInstance().getGameDir(), FabricLoader.getInstance().getConfigDir(), version, Plain.version(), null, !alone,
                List.of("Minecraft " + version + "{modded}"), List.of(), null, alone ? null : "Loading mods", null), alone ? StartAhead.game() : List.of());
        if (Start.on()) Between.mods();
    }
}
