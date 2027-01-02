package rip.antimatter.fabric;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;

/** The very first moment. No class of the game may be loaded here: other mods add their patches in this step too, and those come too late for what is there already. */
public final class PreLaunch implements PreLaunchEntrypoint {
    @Override
    public void onPreLaunch() {
        if (FabricLoader.getInstance().getEnvironmentType() == net.fabricmc.api.EnvType.CLIENT) rip.antimatter.boot.BootClock.mark("main");
    }
}
