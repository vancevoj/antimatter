package ee.vance.antimatter;

import ee.vance.antimatter.boot.BootClock;
import ee.vance.antimatter.client.ClientSetup;
import ee.vance.antimatter.core.Config;
import ee.vance.antimatter.core.Log;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLPaths;

/** For the player's game only: on a dedicated server Antimatter stays out. */
@Mod(value = Antimatter.ID, dist = Dist.CLIENT)
public final class Antimatter {
    public static final String ID = "antimatter";

    public Antimatter(IEventBus modBus, ModContainer container) {
        ee.vance.antimatter.boot.ModOrderProbe.check("construction start");
        ee.vance.antimatter.boot.ModOrderProbe.order();
        modBus.addListener(net.neoforged.bus.api.EventPriority.LOWEST, net.neoforged.fml.event.lifecycle.FMLConstructModEvent.class,
                e -> ee.vance.antimatter.boot.ModOrderProbe.check("construction end"));
        modBus.addListener(net.neoforged.bus.api.EventPriority.HIGHEST, net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent.class,
                e -> ee.vance.antimatter.boot.ModOrderProbe.check("common setup"));
        Config.load(FMLPaths.CONFIGDIR.get());
        BootClock.mark("mod.antimatter");
        ee.vance.antimatter.core.DataLoadWatch.init();
        ee.vance.antimatter.memory.Memory.init();
        ee.vance.antimatter.sim.SimSetup.init();
        ee.vance.antimatter.events.FastBus.init();
        ee.vance.antimatter.join.KeyPairs.prefetch();
        ee.vance.antimatter.worldgen.WorldgenSetup.init();
        ClientSetup.init(modBus);
        ClientSetup.registerConfigScreen(container);
        Log.info("Antimatter " + container.getModInfo().getVersion() + " loaded");
    }
}
