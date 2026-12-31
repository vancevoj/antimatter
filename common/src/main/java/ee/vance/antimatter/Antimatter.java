package ee.vance.antimatter;

import ee.vance.antimatter.boot.BootClock;
import ee.vance.antimatter.client.ClientSetup;
import ee.vance.antimatter.core.Config;
import ee.vance.antimatter.core.Log;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.loading.FMLPaths;

public final class Antimatter {
    public static final String ID = "antimatter";

    public Antimatter(IEventBus bus, ModContainer container) {
        Config.load(FMLPaths.CONFIGDIR.get());
        BootClock.mark("mod.antimatter");
        ee.vance.antimatter.core.DataLoadWatch.init();
        ee.vance.antimatter.memory.Memory.init();
        ee.vance.antimatter.sim.SimSetup.init();
        ee.vance.antimatter.worldgen.WorldgenSetup.init();
        ClientSetup.init(bus);
        Log.info("Antimatter " + container.getModInfo().getVersion() + " loaded");
    }
}
