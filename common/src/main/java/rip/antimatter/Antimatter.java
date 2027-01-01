package rip.antimatter;

import rip.antimatter.boot.BootClock;
import rip.antimatter.client.ClientSetup;
import rip.antimatter.core.Config;
import rip.antimatter.core.Log;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.loading.FMLPaths;

public final class Antimatter {
    public static final String ID = "antimatter";

    public Antimatter(IEventBus bus, ModContainer container) {
        Config.load(FMLPaths.CONFIGDIR.get());
        BootClock.mark("mod.antimatter");
        rip.antimatter.core.DataLoadWatch.init();
        rip.antimatter.memory.Memory.init();
        rip.antimatter.sim.SimSetup.init();
        rip.antimatter.worldgen.WorldgenSetup.init();
        ClientSetup.init(bus);
        Log.info("Antimatter " + container.getModInfo().getVersion() + " loaded");
    }
}
