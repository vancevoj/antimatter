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

import java.nio.file.Path;
import java.util.List;

/** The very first moment. No class of the game may be loaded here: other mods add their patches in this step too, and those come too late for what is there already. */
public final class PreLaunch implements PreLaunchEntrypoint {
    @Override
    public void onPreLaunch() {
        if (FabricLoader.getInstance().getEnvironmentType() != net.fabricmc.api.EnvType.CLIENT) return;
        rip.antimatter.boot.BootClock.mark("main");
        rip.antimatter.start.StartLog.log("Fabric has prepared the mods");
        if (last()) start();
        else if (!wanted()) StartAhead.forget(FabricLoader.getInstance().getConfigDir());
        else if (EarlyRoom.open(plan())) StartLater.set(() -> breathe());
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

    // Ixeris draws in a thread of its own and claims the game's drawing for it; our window has claimed it for this one
    private static boolean wanted() {
        return Feature.BOOT_INSTANT.on() && !FabricLoader.getInstance().isModLoaded("ixeris");
    }

    /** What the window has to know (Start.Plan): with the title when Antimatter is alone, else with the title of the last start or the logo until the other mods are ready. */
    private static Object[] plan() {
        FabricLoader l = FabricLoader.getInstance();
        boolean alone = Solo.alone();
        String version = l.getModContainer("minecraft").orElseThrow().getMetadata().getVersion().getFriendlyString();
        return new Object[]{l.getLaunchArguments(false), l.getGameDir(), l.getConfigDir(), version, Plain.version(), null, !alone, List.of("Minecraft " + version + "{modded}"), List.of(), null, alone ? null : "Loading mods", null};
    }

    /** The window opens here, before the game's own main method. */
    @SuppressWarnings("unchecked")
    private static void start() {
        if (!wanted()) {
            StartAhead.forget(FabricLoader.getInstance().getConfigDir());
            return;
        }
        Object[] p = plan();
        Start.begin(new Start.Plan((String[]) p[0], (Path) p[1], (Path) p[2], (String) p[3], (String) p[4], null, (Boolean) p[6], (List<String>) p[7], (List<String>) p[8], null, (String) p[10], null), Solo.alone() ? StartAhead.game() : List.of());
        if (Start.on()) breathe();
    }

    private static void breathe() {
        Between.mods();
    }
}
