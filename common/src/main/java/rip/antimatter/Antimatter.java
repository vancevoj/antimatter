package rip.antimatter;

import rip.antimatter.boot.BootClock;
import rip.antimatter.client.ClientSetup;
import rip.antimatter.core.Config;
import rip.antimatter.core.Log;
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
        rip.antimatter.boot.ModOrderProbe.check("construction start");
        rip.antimatter.boot.ModOrderProbe.order();
        modBus.addListener(net.neoforged.bus.api.EventPriority.LOWEST, net.neoforged.fml.event.lifecycle.FMLConstructModEvent.class,
                e -> rip.antimatter.boot.ModOrderProbe.check("construction end"));
        modBus.addListener(net.neoforged.bus.api.EventPriority.HIGHEST, net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent.class,
                e -> rip.antimatter.boot.ModOrderProbe.check("common setup"));
        Config.load(FMLPaths.CONFIGDIR.get());
        BootClock.mark("mod.antimatter");
        rip.antimatter.core.DataLoadWatch.init();
        rip.antimatter.memory.Memory.init();
        rip.antimatter.sim.SimSetup.init();
        rip.antimatter.events.FastBus.init();
        rip.antimatter.join.KeyPairs.prefetch();
        rip.antimatter.worldgen.WorldgenSetup.init();
        ClientSetup.init(modBus);
        ClientSetup.registerConfigScreen(container);
        Log.info("Antimatter " + container.getModInfo().getVersion() + " loaded");
    }
}
