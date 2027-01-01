package ee.vance.antimatter.memory;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import net.neoforged.fml.loading.FMLPaths;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Client resource and render thread counters. No game tick callbacks. */
public final class Memory {
    private Memory() { }

    public static void init() {
        GridUnion.start();
        DfuCache.init(FMLPaths.GAMEDIR.get());
        MemStats.start();
        runAsync("client startup");
    }

    public static void runAsync(String why) {
        if (!Feature.MEM_JIJ.on()) return;
        Thread worker = new Thread(() -> {
            try {
                List<Path> roots = new ArrayList<>();
                ee.vance.antimatter.platform.Seam.modRoots(roots::add, name -> Log.warn("Missing mod root " + name));
                JijSlim.run(FMLPaths.GAMEDIR.get(), roots);
            } catch (Throwable t) {
                Guard.fail(Feature.MEM_JIJ, t);
            }
        }, "Antimatter memory pass (" + why + ")");
        worker.setDaemon(true);
        worker.setPriority(Thread.MIN_PRIORITY);
        worker.start();
    }

    public static List<String> lines() {
        List<String> out = new ArrayList<>(MemStats.lines());
        out.add(JijSlim.line());
        out.add(Ids.line());
        out.add(ModelShare.line());
        out.add(MultipartShare.line());
        out.add(LazyModels.line());
        return out;
    }
}
