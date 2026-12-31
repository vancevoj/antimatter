package ee.vance.antimatter.memory;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Memory diet wiring, client and server. The passes run on a background thread once loading is over (title screen or
 * server started) and again after a world join; each one is idempotent and only touches data it proved immutable.
 */
public final class Memory {
    private Memory() {
    }

    public static void init() {
        // The boot clock's title screen mark can be skipped by quick play and never fires on servers.
        LoadWindow.onLoadingClosed(ee.vance.antimatter.boot.ShapeMemo::clear);
        GridUnion.start();
        MemStats.start();
        DfuCache.init(FMLPaths.GAMEDIR.get());
        // The nested jars were read into the heap during mod discovery; moving them now gives the whole load
        // (model baking, registries) 200 MB more room on a big pack. Later passes catch anything opened after.
        runAsync("mods constructing");
        NeoForge.EVENT_BUS.addListener(ServerTickEvent.Post.class, e -> {
            if (Feature.MEM_PROBE.on()) {
                MemStats.serverTick();
            }
        });
        NeoForge.EVENT_BUS.addListener(ServerStoppedEvent.class, e -> MemStats.serverStopped());
        // The client ran the pass at the title screen already; this one is then a cheap no-op.
        NeoForge.EVENT_BUS.addListener(ServerStartedEvent.class, e -> runAsync("server started"));
    }

    /** Called by the client once the title screen is up with every resource loaded, and after each world join. */
    public static void runAsync(String why) {
        if (!Feature.MEM_JIJ.on()) {
            return;
        }
        Thread t = new Thread(() -> {
            try {
                JijSlim.run(FMLPaths.GAMEDIR.get(), modRoots());
            } catch (Throwable t1) {
                Guard.fail(Feature.MEM_JIJ, t1);
            }
        }, "Antimatter memory pass (" + why + ")");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    private static List<Path> modRoots() {
        List<Path> out = new ArrayList<>();
        ee.vance.antimatter.platform.Seam.modRoots(out::add, name -> Log.warn("Memory: no root path for " + name));
        return out;
    }

    public static List<String> lines() {
        List<String> out = new ArrayList<>(MemStats.lines());
        out.add(JijSlim.line());
        out.add(Ids.line());
        out.add(ShapeIntern.line());
        out.add(DfuCache.line());
        out.add(TemplatePos.line());
        out.add(StateTables.line());
        out.add(StateShare.line());
        out.add(ModelShare.line());
        out.add(MultipartShare.line());
        out.add(LazyModels.line());
        return out;
    }
}
