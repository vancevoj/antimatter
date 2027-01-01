package ee.vance.antimatter.boot.cache;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Classes loaded ahead of demand on spare cores ({@code boot.prefetch}).
 *
 * <p>The game asks for its classes one at a time, mostly on one thread (bootstrap, registries, the client's
 * constructor, setup events), and each request reads, transforms, defines and links the class right there. This
 * walks the list of classes the last launch of this pack loaded, in the order it loaded them, on worker threads,
 * so most requests find their class already defined. Loading defines a class without running its static
 * initializer, so nothing observable happens early; a class that fails to load is skipped (the game's own request
 * later fails the same way, as without this). A first launch uses the order of the classes every pack loads
 * (Minecraft, NeoForge and FML; recorded on a bare client and shipped in the jar).
 *
 * <p>Starts only once Mixin's configuration is final, and skips every class Mixin may change (they load on demand,
 * in the game's own order), so mixins see exactly what they would see without it.
 */
public final class Prefetch {
    static final String BASE = "/antimatter/classtrace-base.txt.gz";
    private static final List<String> SEEN = new ArrayList<>();
    private static volatile boolean recording = true;
    private static volatile Prefetch running;

    private final ClassLoader loader;
    private final ConcurrentLinkedQueue<String> queue;
    private final int total;
    private final String source;
    private final AtomicInteger loaded = new AtomicInteger();
    private final AtomicInteger skipped = new AtomicInteger();
    private final AtomicInteger failed = new AtomicInteger();
    private final AtomicInteger already = new AtomicInteger();
    private final AtomicLong nanos = new AtomicLong();
    private volatile boolean stop;
    private double startAt = -1, endAt = -1;
    private int threads;

    private Prefetch(ClassLoader loader, List<String> names, String source) {
        this.loader = loader;
        this.queue = new ConcurrentLinkedQueue<>(names);
        this.total = names.size();
        this.source = source;
    }

    /** Every class the game layer loaded, in order (from the transformer front). */
    static void record(String name) {
        if (recording) {
            synchronized (SEEN) {
                SEEN.add(name);
            }
        } else if (worldRecording) {
            synchronized (WORLD) {
                if (WORLD.size() < WORLD_MAX) {
                    WORLD.add(name);
                }
            }
        }
    }

    // ---------------------------------------------------------------------------------------------- world classes
    // (join.prefetch) Classes a session first needed after loading finished: the world join, the first frames, screens,
    // entity and block renderers, particles, packets. Loaded ahead on the title screen of the next launch, so the join
    // and the first minutes in a world find them defined instead of loading them on the render or server thread.

    private static final List<String> WORLD = new ArrayList<>();
    private static final int WORLD_MAX = 30_000;
    private static volatile boolean worldRecording;
    private static volatile boolean worldSaved;
    /** Classes Mixin may change (from the boot prefetch's start): never loaded ahead, as at boot. */
    private static volatile Set<String> mixinMayChange;
    private static volatile Prefetch world;
    /** A world was joined this session (only then is the trace worth keeping). */
    public static volatile boolean sawWorld;

    static Path worldTraceFile() {
        return net.minecraftforge.fml.loading.FMLPaths.GAMEDIR.get().resolve(".antimatter").resolve("classtrace-world.txt.gz");
    }

    /** After a few minutes in a world, or when leaving it: this session's world classes join the list for the next. */
    public static void saveWorld() {
        saveWorld(false);
    }

    private static synchronized void saveWorld(boolean now) {
        if (!worldRecording || worldSaved) {
            return;
        }
        worldSaved = true;
        worldRecording = false;
        List<String> names;
        synchronized (WORLD) {
            names = new ArrayList<>(WORLD);
            WORLD.clear();
        }
        Runnable save = () -> {
            try {
                // keep what earlier sessions needed: a class used once in a while still loads ahead
                List<String> old = read(worldTraceFile());
                java.util.LinkedHashSet<String> all = new java.util.LinkedHashSet<>(old != null ? old : List.of());
                all.addAll(names);
                List<String> out = new ArrayList<>(all);
                if (out.size() > WORLD_MAX) {
                    out = out.subList(out.size() - WORLD_MAX, out.size());
                }
                write(worldTraceFile(), out);
                Log.info("World class trace: " + names.size() + " classes this session, " + out.size() + " kept for the next launch");
            } catch (Throwable e) {
                Log.warn("World class trace: could not save (" + e + ")");
            }
        };
        if (now) {
            save.run();
            return;
        }
        Thread t = new Thread(save, "Antimatter class trace save");
        t.setDaemon(true);
        t.start();
    }

    /** Boot is over: start recording world classes and load the last sessions' ones ahead, at the lowest priority. */
    private static void startWorld() {
        if (!Feature.JOIN_PREFETCH.on()) {
            return;
        }
        worldRecording = true;
        // a session that ends before leaving its world (quit, a bench) still hands its classes on, if it saw a world
        ee.vance.antimatter.early.AtExit.add("world class trace", () -> {
            if (sawWorld) {
                saveWorld(true);
            }
        });
        Set<String> skip = mixinMayChange;
        if (skip == null) {
            return; // the boot prefetch did not run (or Mixin's set is unknown): record only
        }
        try {
            List<String> names = read(worldTraceFile());
            if (names == null || names.isEmpty()) {
                return;
            }
            List<String> todo = new ArrayList<>(names.size());
            for (String n : names) {
                if (!skip.contains(n) && !n.contains("$Anonymous$") && !n.startsWith("org.spongepowered.asm.synthetic.")) {
                    todo.add(n);
                }
            }
            Prefetch p = new Prefetch(Prefetch.class.getClassLoader(), todo, "last sessions' worlds");
            p.skipped.set(names.size() - todo.size());
            p.threads = 1;
            world = p;
            p.startAt = ee.vance.antimatter.boot.BootClock.now();
            Thread t = new Thread(p::work, "Antimatter prefetch world");
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            t.start();
            Log.info(String.format("World class prefetch: %d classes from the last sessions' worlds on 1 low priority thread (%d left to Mixin's order)",
                    todo.size(), p.skipped.get()));
        } catch (Throwable t) {
            Guard.fail(Feature.JOIN_PREFETCH, t);
        }
    }

    private static List<String> read(Path f) throws Exception {
        if (!Files.isRegularFile(f)) {
            return null;
        }
        String fp = Fingerprint.compute();
        List<String> out = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new GZIPInputStream(Files.newInputStream(f)), StandardCharsets.UTF_8))) {
            String first = r.readLine();
            if (first == null || !first.equals("#" + fp)) {
                return null; // another mod set: its classes are not this one's
            }
            for (String l; (l = r.readLine()) != null; ) {
                out.add(l);
            }
        }
        return out;
    }

    private static void write(Path f, List<String> names) throws Exception {
        Files.createDirectories(f.getParent());
        Path tmp = f.resolveSibling(f.getFileName() + ".tmp");
        try (var out = new java.io.OutputStreamWriter(new GZIPOutputStream(Files.newOutputStream(tmp)), StandardCharsets.UTF_8)) {
            out.write("#" + Fingerprint.compute() + "\n");
            for (String n : names) {
                out.write(n);
                out.write('\n');
            }
        }
        Files.move(tmp, f, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
    }

    public static String worldReport() {
        Prefetch p = world;
        if (p == null) {
            return "World class prefetch: " + (!Feature.JOIN_PREFETCH.on() ? "off" : worldRecording ? "recording this session" : "nothing to load");
        }
        return String.format("World class prefetch: %d of %d classes loaded ahead (%d failed, %d left to Mixin's order), %.1f s of thread time%s",
                p.loaded.get(), p.total, p.failed.get(), p.skipped.get(), p.nanos.get() / 1e9, p.endAt < 0 ? ", running" : "");
    }

    static Path traceFile() {
        return net.minecraftforge.fml.loading.FMLPaths.GAMEDIR.get().resolve(".antimatter").resolve("classtrace.txt.gz");
    }

    /** Everything is loaded: this launch's order becomes the next launch's list. */
    public static void loadedAll() {
        if (!recording) {
            return;
        }
        recording = false;
        startWorld();
        Prefetch p = running;
        if (p != null) {
            p.stop = true;
        }
        List<String> names;
        synchronized (SEEN) {
            names = new ArrayList<>(SEEN);
            SEEN.clear();
        }
        if (names.isEmpty()) {
            return;
        }
        Thread t = new Thread(() -> save(names), "Antimatter class trace save");
        t.setDaemon(true);
        t.start();
    }

    private static void save(List<String> names) {
        try {
            Path f = traceFile();
            Files.createDirectories(f.getParent());
            Path tmp = f.resolveSibling("classtrace.tmp");
            String fp = Fingerprint.compute();
            try (var out = new java.io.OutputStreamWriter(new GZIPOutputStream(Files.newOutputStream(tmp)), StandardCharsets.UTF_8)) {
                out.write("#" + fp + "\n");
                for (String n : names) {
                    out.write(n);
                    out.write('\n');
                }
            }
            Files.move(tmp, f, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            String dump = System.getProperty("antimatter.boot.traceDump");
            if (dump != null) {
                Files.write(Path.of(dump), names, StandardCharsets.UTF_8);
            }
        } catch (Throwable t) {
            Log.warn("Class trace: could not save (" + t + ")");
        }
    }

    /** From the transformer front once Mixin's configuration is final. */
    static void start(Set<String> mixinMayChange) {
        Prefetch.mixinMayChange = mixinMayChange;
        if (!Feature.BOOT_PREFETCH.on() || running != null) {
            return;
        }
        try {
            ClassLoader cl = Prefetch.class.getClassLoader();
            String source;
            List<String> names = readTrace();
            if (names != null) {
                source = "last launch";
            } else {
                names = readBase();
                source = "base list";
            }
            if (names == null || names.isEmpty()) {
                return;
            }
            List<String> todo = new ArrayList<>(names.size());
            int skip = 0;
            for (String n : names) {
                if (mixinMayChange.contains(n) || n.contains("$Anonymous$") || n.startsWith("org.spongepowered.asm.synthetic.")) {
                    skip++;
                } else {
                    todo.add(n);
                }
            }
            // Antimatter's classes first, then menu mods' classes, then the rest, each in load order.
            if (Feature.BOOT_MOD_ORDER.on()) {
                todo = MenuFirst.current().order(todo, n -> n);
            }
            Prefetch p = new Prefetch(cl, todo, source);
            p.skipped.set(skip);
            int cores = Runtime.getRuntime().availableProcessors();
            p.threads = Math.max(1, Math.min(Integer.getInteger("antimatter.boot.prefetchThreads", (cores - 2) / 2), 6));
            running = p;
            p.startAt = ee.vance.antimatter.boot.BootClock.now();
            for (int i = 0; i < p.threads; i++) {
                Thread t = new Thread(p::work, "Antimatter prefetch " + i);
                t.setDaemon(true);
                t.setPriority(Thread.NORM_PRIORITY - 1);
                t.start();
            }
            Log.info(String.format("Class prefetch: %d classes from the %s on %d threads (%d left to load on demand: Mixin may change them)",
                    todo.size(), source, p.threads, skip));
        } catch (Throwable t) {
            Guard.fail(Feature.BOOT_PREFETCH, t);
        }
    }

    private void work() {
        String n;
        while (!stop && Feature.BOOT_PREFETCH.on() && (n = queue.poll()) != null) {
            long t0 = System.nanoTime();
            try {
                Class.forName(n, false, loader);
                loaded.incrementAndGet();
            } catch (Throwable t) {
                failed.incrementAndGet();
            }
            nanos.addAndGet(System.nanoTime() - t0);
        }
        synchronized (this) {
            if (endAt < 0 && (queue.isEmpty() || stop)) {
                endAt = ee.vance.antimatter.boot.BootClock.now();
            }
        }
    }

    private static List<String> readTrace() {
        try {
            Path f = traceFile();
            if (!Files.isRegularFile(f)) {
                return null;
            }
            String fp = Fingerprint.compute();
            List<String> out = new ArrayList<>();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(new GZIPInputStream(Files.newInputStream(f)), StandardCharsets.UTF_8))) {
                String first = r.readLine();
                if (first == null || !first.equals("#" + fp)) {
                    return null;
                }
                for (String l; (l = r.readLine()) != null; ) {
                    out.add(l);
                }
            }
            return out;
        } catch (Throwable t) {
            return null;
        }
    }

    private static List<String> readBase() throws IOException {
        try (InputStream in = Prefetch.class.getResourceAsStream(BASE)) {
            if (in == null) {
                return null;
            }
            List<String> out = new ArrayList<>();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(new GZIPInputStream(in), StandardCharsets.UTF_8))) {
                for (String l; (l = r.readLine()) != null; ) {
                    if (!l.isEmpty() && !l.startsWith("#")) {
                        out.add(l);
                    }
                }
            }
            return out;
        }
    }

    public static String report() {
        Prefetch p = running;
        if (p == null) {
            return "Class prefetch: " + (Feature.BOOT_PREFETCH.on() ? "not started" : "off");
        }
        return String.format("Class prefetch: %d of %d classes from the %s loaded ahead on %d threads (%d failed to load, %d left to Mixin's order), %.1f s of thread time, %.2f s to %s",
                p.loaded.get(), p.total, p.source, p.threads, p.failed.get(), p.skipped.get(), p.nanos.get() / 1e9, p.startAt,
                p.endAt < 0 ? "running" : String.format("%.2f s", p.endAt));
    }
}
