package rip.antimatter.land;

import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.lang.management.ManagementFactory;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/** What all land around one place costs the processor: from the seed, from the disk and from columns that were kept. Without a game, so without its uploads. */
@EnabledIfSystemProperty(named = "antimatter.microbench", matches = "true")
class LandMicroBench {
    private static final int THREADS = Integer.getInteger("land.threads", 4);
    /** 1440 lines and a field of view of 70 degrees: how wide a block is on the screen from one block away. */
    private static final double PER_BLOCK = 1440 / (2 * Math.tan(Math.toRadians(35)));

    private record Cost(int pieces, long rectangles, double wall, double processor, double columns, double mesh, double corners) {
    }

    private static Cost all(ExecutorService threads, LandStore store, LandStore.Maker maker, LandView.Eye eye, boolean pack) throws Exception {
        Set<Long> there = ConcurrentHashMap.newKeySet();
        AtomicLong columns = new AtomicLong(), mesh = new AtomicLong(), corners = new AtomicLong(), rectangles = new AtomicLong(), processor = new AtomicLong();
        var clock = ManagementFactory.getThreadMXBean();
        long start = System.nanoTime();
        for (LandView.Choice c; (c = LandView.choose(eye, there::contains)).missing().length > 0; ) {
            long[] keys = c.missing();
            AtomicInteger next = new AtomicInteger();
            Future<?>[] workers = new Future[THREADS];
            for (int t = 0; t < THREADS; t++) {
                workers[t] = threads.submit(() -> {
                    long begin = clock.getCurrentThreadCpuTime();
                    LandMesher mesher = new LandMesher();
                    for (int i; (i = next.getAndIncrement()) < keys.length; ) {
                        long a = clock.getCurrentThreadCpuTime();
                        long[] all = store.withRim(keys[i], maker);
                        long b = clock.getCurrentThreadCpuTime();
                        LandMesher.Mesh m = mesher.mesh(keys[i], all);
                        long d = clock.getCurrentThreadCpuTime();
                        if (pack) LandVertices.make(m, true, 15, new int[16], true).free();
                        corners.addAndGet(clock.getCurrentThreadCpuTime() - d);
                        mesh.addAndGet(d - b);
                        columns.addAndGet(b - a);
                        rectangles.addAndGet(m.count());
                        there.add(keys[i]);
                    }
                    processor.addAndGet(clock.getCurrentThreadCpuTime() - begin);
                });
            }
            for (Future<?> f : workers) f.get();
        }
        return new Cost(there.size(), rectangles.get(), (System.nanoTime() - start) / 1e9, processor.get() / 1e9, columns.get() / 1e9, mesh.get() / 1e9, corners.get() / 1e9);
    }

    private static void say(String what, Cost c) {
        System.out.printf("LAND %-34s %6d pieces %9d rectangles  processor %6.2f s = columns %6.2f + rectangles %5.2f + corners %5.2f, %d threads %5.2f s%n",
                what, c.pieces, c.rectangles, c.processor, c.columns, c.mesh, c.corners, THREADS, c.wall);
    }

    @Test
    void allLandAroundOnePlace(@TempDir Path folder) throws Exception {
        SharedConstants.tryDetectVersion();
        net.neoforged.fml.loading.LoadingModList.of(List.of(), List.of(), List.of(), List.of(), java.util.Map.of());
        Bootstrap.bootStrap();
        HolderLookup.Provider all = VanillaRegistries.createLookup();
        var stem = all.lookupOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).value().createWorldDimensions().get(LevelStem.OVERWORLD).orElseThrow();
        var g = (NoiseBasedChunkGenerator) stem.generator();
        LandLook looks = new LandLook(folder.resolve("biomes.txt"), true);
        for (int round = 0; round < 2; round++) for (double[] kind : new double[][]{{3, 4096, 0}, {2, 16384, 0}, {5, 4096, 1}, {4, 8192, 1}}) {
            // Another seed each time, so that no formula remembers anything.
            RandomState r = RandomState.create(g.generatorSettings().value(), all.lookupOrThrow(Registries.NOISE), 4711 + round * 10 + (long) kind[0]);
            AtomicLong formulas = new AtomicLong();
            LandStore.Maker maker = new LandSeed(() -> {
                long start = System.nanoTime();
                LandGround ground = new LandNoise(g, r);
                formulas.addAndGet(System.nanoTime() - start);
                return ground;
            }, looks);
            ExecutorService threads = Executors.newFixedThreadPool(THREADS);
            LandView.Eye eye = new LandView.Eye(100, 90, 100, 1, 0, PER_BLOCK / kind[0], (int) kind[1], 272, 0);
            boolean pack = kind[2] != 0;
            String name = (pack ? "pack " : "own ") + (int) kind[1] + " blocks, " + (int) kind[0] + " pixels: ";
            Path disk = folder.resolve(round + "-" + (int) kind[0]);
            LandStore store = new LandStore(new LandFiles(disk, true), 6144);
            Cost seed = all(threads, store, maker, eye, pack);
            Cost kept = all(threads, store, maker, eye, pack);
            store.save();
            Cost read = all(threads, new LandStore(new LandFiles(disk, true), 6144), maker, eye, pack);
            // A new land over the same files, as after switching a shader pack: what it paints again although nothing was learned.
            LandStore again = new LandStore(new LandFiles(disk, true), 6144);
            all(threads, again, maker, eye, pack);
            var clock = ManagementFactory.getThreadMXBean();
            List<Long> guessed = again.guessed(k -> true);
            int[] changed = {0};
            double painted = threads.submit(() -> {
                long start = clock.getCurrentThreadCpuTime();
                for (long key : guessed) again.paint(key, maker, k -> changed[0]++);
                return (clock.getCurrentThreadCpuTime() - start) / 1e9;
            }).get();
            if (round > 0) System.out.printf("LAND %-34s %d pieces, %.2f s of processor time, %d pictures changed, %d left%n", name + "painted again", guessed.size(), painted, changed[0], again.guessed(k -> true).size());
            threads.shutdown();
            if (round == 0) continue; // the first time everything is slow
            say(name + "seed", seed);
            say(name + "disk", read);
            say(name + "kept", kept);
            System.out.printf("LAND %-34s %.3f s for each of %d threads%n", name + "formulas", formulas.get() / 1e9 / THREADS, THREADS);
        }
    }
}
