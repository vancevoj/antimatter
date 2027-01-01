package ee.vance.antimatter.bench;

import ee.vance.antimatter.api.ShaderBridge;
import ee.vance.antimatter.client.BenchmarkScreen;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.early.GlowBench;
import ee.vance.antimatter.frame.FrameHooks;
import ee.vance.antimatter.frame.FrameTimeline;
import ee.vance.antimatter.frame.GpuTimer;
import ee.vance.antimatter.machine.Machine;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.server.IntegratedServer;

/**
 * The benchmark: a world of its own from a fixed seed, a few tests in it, each measured frame by frame, and everything as it was
 * afterwards. What it changes for that time (limits of the frame rate, the shader pack) is written down before, so that a game that
 * ends in the middle is put right by the next start. Render thread, but for the server's own commands.
 */
public final class Bench {
    private static final long SEED = 20261215L, SECOND = 1_000_000_000L;

    /** One stretch of a run. {@code row}: the line of the result it belongs to, null: nothing is measured. {@code phase}: what the site calls it. */
    record Test(String row, String phase, Stage stage, int seconds, boolean pack) {
        String words() {
            return row == null ? "Warming Up" : row;
        }
    }

    /** With shaders the flight without them is shorter: it is there to compare with. */
    static List<Test> plan(boolean shaders) {
        var out = new ArrayList<Test>();
        int lap = shaders ? 15 : 30;
        out.add(new Test(null, null, Stage.FLIGHT, 15, false));
        out.add(new Test("World Flight", "automatic", Stage.FLIGHT, lap, false));
        out.add(new Test("World Flight", "repeat", Stage.FLIGHT, lap, false));
        if (shaders) {
            out.add(new Test(null, null, Stage.FLIGHT, 15, true));
            out.add(new Test("World Flight", "shader-default", Stage.FLIGHT, 30, true));
        }
        out.add(new Test("Crowd", null, Stage.CROWD, 15, shaders));
        out.add(new Test("Storage Room", null, Stage.STORAGE, 15, shaders));
        out.add(new Test("New Land", null, Stage.NEW_LAND, 20, shaders));
        return out;
    }

    /** About how long a run takes, in minutes. */
    public static int minutes(boolean shaders) {
        int s = 15 + (shaders ? 25 : 0);
        for (Test t : plan(shaders)) s += t.seconds + t.stage.settle;
        return Math.round(s / 60f);
    }

    private enum State { OPEN, ENTER, PACK, SETTLE, MEASURE }

    private static Bench run;
    private static boolean recovered;
    private static Result last;

    // ---- what the pages ask for

    public static boolean running() {
        return run != null;
    }

    /** The last result since the game was started, or null. */
    public static Result last() {
        return last;
    }

    /** Antimatter Shaders is there. */
    public static boolean shadersThere() {
        return Addon.there();
    }

    public static boolean shadersUsable() {
        return Addon.usable();
    }

    /** Gets the shader pack, if it is not here yet. */
    public static CompletableFuture<Void> fetch() {
        Path own = folder();
        return CompletableFuture.runAsync(() -> {
            try {
                Pack.get(own);
            } catch (IOException e) {
                throw new IllegalStateException(e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        });
    }

    /** The next tick begins. In a world of one's own that world is saved and closed first, and opened again when the player is done. */
    public static void start(boolean shaders) {
        if (run != null) return;
        run = new Bench(shaders);
        FrameTimeline.watcher = Bench::presented;
    }

    public static void go() {
        if (run != null) run.again = true;
    }

    public static void stop() {
        if (run != null) run.stop = true;
    }

    /** The world one was in before the run: opened again. False: there was none. */
    public static boolean back(Minecraft mc) {
        String id = home;
        home = null;
        if (id == null || !Files.isDirectory(BenchGame.saves(mc).resolve(id))) return false;
        BenchGame.open(mc, id);
        return true;
    }

    /** What the line over the world says. Null while something is measured: then there is only the line. */
    public static String words() {
        Bench b = run;
        if (b == null || b.at < 0) return null;
        return switch (b.state) {
            case MEASURE -> null;
            case PACK -> "Loading the Shader Pack";
            default -> b.plan.get(b.at).words();
        };
    }

    /** 0 to 1, or below 0 when there is nothing to show yet. */
    public static float part() {
        Bench b = run;
        if (b == null || b.at < 0) return -1;
        double done = 0, all = 0;
        for (int i = 0; i < b.plan.size(); i++) {
            Test t = b.plan.get(i);
            double s = t.seconds + t.stage.settle;
            all += s;
            if (i < b.at) done += s;
            else if (i == b.at && b.state == State.MEASURE) done += t.stage.settle + Math.min(t.seconds, (System.nanoTime() - b.since) / 1e9);
        }
        return (float) (done / all);
    }

    // ---- the run

    private static String home;
    private final boolean shaders;
    private final List<Test> plan;
    private final List<GlowBench.Row> rows = new ArrayList<>();
    private final CompletableFuture<String> cpu = CompletableFuture.supplyAsync(Bench::processor);
    private State state = State.OPEN;
    private int at = -1;
    private long since;
    private boolean again, stop, paused, packOn, skipFrame, frameGeneration;
    private BenchGame.Limits limits;
    private boolean packWasOn;
    private String packWas;
    private TrialWorld world;
    private IntegratedServer server;
    private Report report;
    private Report.Load load;
    private Samples lap, row;
    private long withPack, packSince;
    private double firstLap;
    private long counted, looks;
    private boolean restless;
    private String note;

    private Bench(boolean shaders) {
        this.shaders = shaders;
        plan = plan(shaders);
    }

    private static Path folder() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve(".antimatter").resolve("benchmark");
    }

    private static Path notes() {
        return folder().resolve("restore.properties");
    }

    private static Path packs() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("shaderpacks");
    }

    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        Bench b = run;
        if (b == null) {
            if (!recovered && mc.level == null && BenchGame.screen(mc) instanceof TitleScreen && !BenchGame.covered(mc)) {
                recovered = true;
                recover(mc);
            }
            return;
        }
        try {
            b.step(mc);
        } catch (Exception | LinkageError e) {
            Log.error("The benchmark stopped", e);
            b.finish(mc, false, "The benchmark ran into a problem and stopped, details are in the log.");
        }
    }

    private void step(Minecraft mc) throws Exception {
        long now = System.nanoTime();
        if (stop) {
            finish(mc, false, null);
            return;
        }
        switch (state) {
            case OPEN -> {
                if (since == 0) {   // one picture of the page that says so
                    since = now;
                    return;
                }
                if (mc.level != null) {
                    home = BenchGame.own(mc);
                    BenchGame.leave(mc, "Saving your world");
                }
                open(mc);
                state = State.ENTER;
                since = System.nanoTime();
            }
            case ENTER -> {
                Screen s = BenchGame.screen(mc);
                if (s instanceof TitleScreen || s instanceof DisconnectedScreen || now - since > 300 * SECOND) {
                    finish(mc, false, "The world for the benchmark could not be opened.");
                    return;
                }
                if (!BenchGame.free(mc) || mc.getSingleplayerServer() == null) return;
                server = mc.getSingleplayerServer();
                commands(Stage.QUIET);
                BenchGame.limits(mc, BenchGame.Limits.NONE);
                ShaderBridge.renderScaleOverride(100);
                if (frameGeneration = Feature.FRAMEGEN.on()) Feature.FRAMEGEN.duringBenchmark(false);
                report = new Report(mc, cpu.getNow("unknown"));
                report.limits(limits, BenchGame.limits(mc));
                next(mc, 0);
            }
            default -> watch(mc, now);
        }
    }

    private void open(Minecraft mc) throws IOException, InterruptedException {
        limits = BenchGame.limits(mc);
        packWasOn = Addon.on();
        packWas = Addon.pack();
        world = TrialWorld.make(BenchGame.saves(mc));
        var p = new Properties();
        p.setProperty("vsync", String.valueOf(limits.vsync()));
        p.setProperty("maxFps", String.valueOf(limits.maxFps()));
        p.setProperty("idle", limits.idle());
        p.setProperty("shaders", String.valueOf(packWasOn));
        p.setProperty("pack", packWas == null ? "" : packWas);
        p.setProperty("world", world.id);
        p.setProperty("word", world.word);
        Files.createDirectories(folder());
        try (Writer out = Files.newBufferedWriter(notes())) {
            p.store(out, "Antimatter's benchmark puts this back when the game ended in the middle of it");
        }
        if (shaders) Pack.lay(Pack.get(folder()), packs());
        if (packWasOn) Addon.select(packWas, false);
        BenchGame.create(mc, world.id, SEED);
    }

    /** While tests run: is it still our world, does something cover it, is the stretch over. */
    private void watch(Minecraft mc, long now) {
        if (mc.level == null || mc.player == null || mc.getSingleplayerServer() != server) {
            finish(mc, false, "The world of the benchmark was closed.");
            return;
        }
        Screen s = BenchGame.screen(mc);
        if (s instanceof BenchmarkScreen) {
            paused = true;
            if (!again) return;
            again = false;
            BenchGame.show(mc, null);
            paused = false;
            next(mc, at);   // a test with a pause in it says nothing: once more
            return;
        }
        if (s != null || !mc.isWindowActive()) {
            if (BenchGame.covered(mc)) return;
            paused = true;
            BenchGame.show(mc, BenchmarkScreen.paused());
            return;
        }
        if (BenchGame.covered(mc)) {   // resources are loaded again: a pack may do that
            since = now;
            return;
        }
        Test t = plan.get(at);
        switch (state) {
            case PACK -> {
                boolean on = ShaderBridge.packActive();
                if (!on) packSince = now;
                if (Addon.broken() || now - since > 150 * SECOND) {
                    note = "The shader pack did not start, so there are no tests with shaders.";
                    finish(mc, false, note);
                } else if (on && now - packSince > 4 * SECOND) build(t, now);
            }
            case SETTLE -> {
                if (now - since < t.stage.settle * SECOND) return;
                lap = new Samples(t.seconds * SECOND);
                if (t.row != null && first(at)) row = new Samples(spread(at) * SECOND);
                load = new Report.Load();
                causes = new Causes();
                if (mods != null) mods.end();
                mods = ModTime.of(Thread.currentThread());
                worked = -1;
                collections = Report.Load.gc(false);
                timed = GpuTimer.lastSampleFrame();
                FrameHooks.wanted = true;
                withPack = 0;
                skipFrame = true;
                counted = looks = 0;
                since = System.nanoTime();
                state = State.MEASURE;
            }
            case MEASURE -> {
                if (now - since > 2 * SECOND) {   // its number is that of the second before
                    counted += mc.getFps();
                    looks++;
                }
                if (now - since < t.seconds * SECOND) return;
                report.look(mc);
                if (t.row != null) {
                    if (t.pack && withPack < lap.frames() * .98) {
                        finish(mc, false, "The shader pack did not stay on, so this run does not count.");
                        return;
                    }
                    report.test(t.row, t.phase, t.pack, lap, load, causes, mods, withPack);
                    row.append(lap);
                    if ("automatic".equals(t.phase)) firstLap = lap.average();
                    if ("repeat".equals(t.phase)) restless = differ(firstLap, lap.average());
                    Log.info(String.format(Locale.ROOT, "Benchmark: %s%s, %.0f FPS, 1%% low %.0f, the game itself counts %d", t.row, t.pack ? " with shaders" : "", lap.average(), lap.low(100), looks == 0 ? 0 : counted / looks));
                    if (at + 1 >= plan.size() || first(at + 1)) rows.add(new GlowBench.Row(t.row, t.pack, row.average(), row.low(100), row.usual(), row.peaks()));
                }
                if (at + 1 < plan.size()) next(mc, at + 1);
                else finish(mc, true, null);
            }
            default -> {
            }
        }
    }

    /** Two laps over the same land, more than a quarter apart. */
    static boolean differ(double a, double b) {
        return Math.min(a, b) < .75 * Math.max(a, b);
    }

    /** The first of the stretches that make one line of the result. */
    private boolean first(int i) {
        Test t = plan.get(i);
        return i == 0 || t.row == null || !t.row.equals(plan.get(i - 1).row) || t.pack != plan.get(i - 1).pack;
    }

    private int spread(int i) {
        int s = plan.get(i).seconds;
        while (++i < plan.size() && !first(i)) s += plan.get(i).seconds;
        return s;
    }

    private void next(Minecraft mc, int i) {
        at = i;
        Test t = plan.get(i);
        if (t.pack && !packOn) {
            packOn = true;
            state = State.PACK;
            since = packSince = System.nanoTime();
            Addon.select(Pack.COPY, true);
            return;
        }
        build(t, System.nanoTime());
    }

    private void build(Test t, long now) {
        var all = new ArrayList<String>();
        for (Stage s : Stage.values()) all.addAll(s.clear());
        all.addAll(t.stage.build());
        double[] e = t.stage.eye(0);
        all.add(String.format(Locale.ROOT, "tp @a %.2f %.2f %.2f %.1f %.1f", e[0], e[1], e[2], e[3], e[4]));
        commands(all);
        since = now;
        state = State.SETTLE;
    }

    private void commands(List<String> all) {
        IntegratedServer s = server;
        s.execute(() -> {
            var who = s.createCommandSourceStack().withSuppressedOutput();
            for (String c : all) s.getCommands().performPrefixedCommand(who, c);
        });
    }

    /** Right before the world is drawn: the eye goes where the test wants it. */
    public static void beforeFrame() {
        Bench b = run;
        if (b == null || b.at < 0 || b.paused || b.stop) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.getSingleplayerServer() != b.server) return;
        BenchGame.eye(mc, b.plan.get(b.at).stage.eye(b.state == State.MEASURE ? (System.nanoTime() - b.since) / 1e9 : 0));
    }

    private Causes causes;
    private ModTime mods;
    private long worked, collections, timed;

    /** What this frame waited for, as far as the numbers tell. */
    private void why(long ns) {
        long cpu = Report.Load.thread(), gc = Report.Load.gc(false);
        causes.frame(FrameTimeline.frameIndex(), ns, worked < 0 || cpu < 0 ? -1 : cpu - worked, gc != collections, Math.max(0, System.nanoTime() - FrameTimeline.submit()));
        worked = cpu;
        collections = gc;
        long sample = GpuTimer.lastSampleFrame();
        if (sample == timed) return;
        timed = sample;
        causes.graphics(sample, (long) GpuTimer.lastGpuTime());
    }

    /** A picture was handed to the screen, {@code ns} after the one before. */
    private static void presented(long ns) {
        Bench b = run;
        if (b == null || b.state != State.MEASURE || b.paused || b.stop) return;
        if (b.skipFrame) {   // it began before the test did
            b.skipFrame = false;
            return;
        }
        Test t = b.plan.get(b.at);
        if (b.lap.nanos() >= t.seconds * SECOND) return;
        b.lap.add(ns);
        b.why(ns);
        if (t.pack && ShaderBridge.packActive()) b.withPack++;
    }

    private void finish(Minecraft mc, boolean complete, String problem) {
        if (run != this) return;
        run = null;
        FrameTimeline.watcher = null;
        FrameHooks.wanted = false;
        if (mods != null) mods.end();
        boolean removed = false;
        try {
            if (packOn) Addon.select(Pack.COPY, false);
        } catch (RuntimeException | LinkageError e) {
            Log.warn("The benchmark's shader pack could not be switched off (" + e + ")");
        }
        try {
            // from then on the only world there can be is the benchmark's: the player's own was closed before
            if (state != State.OPEN && mc.level != null) BenchGame.leave(mc, "Closing the world of the benchmark");
            if (mc.getSingleplayerServer() == null) removed = world == null || world.remove();
        } catch (RuntimeException | LinkageError e) {
            Log.warn("The world of the benchmark could not be closed (" + e + ")");
        }
        ShaderBridge.renderScaleOverride(0);
        if (frameGeneration) Feature.FRAMEGEN.duringBenchmark(true);
        restore(mc, limits, packOn || packWasOn, packWasOn, packWas);
        Log.info("Benchmark: " + (complete ? "complete" : problem == null ? "stopped" : problem));
        if (removed) forget();
        else if (world != null) Log.warn("The world of the benchmark is still there, the next start removes it: " + world.id);
        if (!complete) {
            if (mc.level == null) BenchGame.show(mc, BenchmarkScreen.start(new TitleScreen(), problem));
            return;
        }
        last = result(mc, removed);
        BenchGame.show(mc, BenchmarkScreen.result(last));
    }

    private Result result(Minecraft mc, boolean removed) {
        var r = new Result();
        r.rows.addAll(rows);
        String loader = switch (Report.loader()) {
            case "forge" -> "Forge";
            case "fabric" -> "Fabric";
            default -> "no mod loader";
        };
        r.line = "Minecraft " + BenchGame.version() + ", " + loader + ", Antimatter " + Report.version("antimatter").replace(BenchGame.version() + "-", "");
        r.facts.add(new String[]{"Processor", clean(cpu.getNow("Unknown"))});
        r.facts.add(new String[]{"Graphics", clean(Machine.glRenderer)});
        r.facts.add(new String[]{"Graphics API", BenchGame.api()});
        r.facts.add(new String[]{"Memory", Math.round(Machine.TOTAL_RAM / 1073741824.0) + " GB, " + String.format(Locale.ROOT, "%.1f", Machine.MAX_HEAP / 1073741824.0) + " GB for Minecraft"});
        r.facts.add(new String[]{"System", clean(Machine.OS)});
        r.facts.add(new String[]{"Resolution", mc.getWindow().getWidth() + " x " + mc.getWindow().getHeight()});
        r.facts.add(new String[]{"Render Distance", mc.options.getEffectiveRenderDistance() + " chunks"});
        r.facts.add(new String[]{"Distant Land", Feature.DISTANT_LAND.on() ? "On" : "Off"});
        r.facts.add(new String[]{"Preset", report.preset()});
        r.facts.add(new String[]{"Quality", quality(BenchGame.quality(mc))});
        r.facts.add(new String[]{"Shaders", shaders ? "Sildur's Vibrant v2.03 Medium" : "None"});
        if (restless) r.note = "The two flights differ a lot, so something else was using the computer.";
        else r.note = report.advice(mc);
        r.json = report.json(removed);
        return r;
    }

    private static String quality(String s) {
        return s.isEmpty() ? "Unknown" : s.charAt(0) + s.substring(1).toLowerCase(Locale.ROOT);
    }

    /** What the tests are, for the page before a run: the name and a few words. */
    public static List<String[]> about(boolean shaders) {
        var out = new ArrayList<String[]>();
        if (shaders) out.add(new String[]{"World Flight", "Without shaders, to compare"});
        out.add(new String[]{"World Flight", "There and back over the same land"});
        out.add(new String[]{"Crowd", "256 animals and villagers"});
        out.add(new String[]{"Storage Room", "512 chests, signs, bells and banners"});
        out.add(new String[]{"New Land", "Land that is generated on the way"});
        return out;
    }

    private static String clean(String s) {
        String t = s.replaceAll("\\((R|TM|tm|r)\\)", "").replaceAll("^\\d+x ", "").replaceAll("(?i) +@ .*", "").replaceAll("(?i)\\b(CPU|processor|\\d+-core)\\b", "").replaceAll("/PCIe.*", "").replaceAll(" {2,}", " ").strip();
        return t.isEmpty() ? "Unknown" : t;
    }

    private static String processor() {
        String name = "";
        try {
            name = BenchGame.processor();
        } catch (LinkageError | RuntimeException unsupported) {
            // the system's own words below
        }
        if (name != null && !name.isBlank() && !name.toLowerCase(Locale.ROOT).contains("unknown")) return name;
        try (var lines = Files.lines(Path.of("/proc/cpuinfo"))) {
            return lines.filter(l -> l.startsWith("model name")).map(l -> l.substring(l.indexOf(':') + 1).strip()).findFirst().orElse("Unknown");
        } catch (IOException | RuntimeException none) {
            String id = System.getenv("PROCESSOR_IDENTIFIER");
            return id == null || id.isBlank() ? "Unknown" : id;
        }
    }

    // ---- as it was

    private static void restore(Minecraft mc, BenchGame.Limits limits, boolean packs, boolean on, String pack) {
        try {
            if (limits != null) {
                BenchGame.limits(mc, limits);
                mc.options.save();   // the game may have written the values of the run
            }
        } catch (RuntimeException | LinkageError e) {
            Log.warn("The benchmark could not put the frame rate limits back (" + e + ")");
        }
        try {
            if (packs) Addon.select(pack == null ? "" : pack, on);
        } catch (RuntimeException | LinkageError e) {
            Log.warn("The benchmark could not put the shader pack back (" + e + ")");
        }
        Pack.clear(packs());
    }

    private static void forget() {
        try {
            Files.deleteIfExists(notes());
        } catch (IOException | RuntimeException e) {
            Log.warn("The benchmark could not remove its notes (" + e + ")");
        }
    }

    /** The last game ended in the middle of a run. */
    private static void recover(Minecraft mc) {
        if (!Files.isRegularFile(notes())) return;
        try {
            var p = new Properties();
            try (Reader in = Files.newBufferedReader(notes())) {
                p.load(in);
            }
            var now = BenchGame.limits(mc);
            // Whoever has changed something since then has it as they want it.
            boolean still = !now.vsync() && now.maxFps() == 260;
            int fps = number(p.getProperty("maxFps"));
            var own = fps >= 10 && fps <= ee.vance.antimatter.early.FpsCap.MOST && still ? new BenchGame.Limits("true".equals(p.getProperty("vsync")), fps, p.getProperty("idle", "minimized")) : null;
            boolean pack = Pack.COPY.equals(Addon.pack()) || "true".equals(p.getProperty("shaders")) && !Addon.on();
            restore(mc, own, pack, "true".equals(p.getProperty("shaders")), p.getProperty("pack"));
            TrialWorld w = TrialWorld.found(BenchGame.saves(mc), p.getProperty("world"), p.getProperty("word"));
            if (w == null || w.remove()) forget();
            Log.info("The benchmark was interrupted the last time, its changes are undone");
        } catch (IOException | RuntimeException e) {
            Log.warn("The benchmark's notes could not be read (" + e + ")");
        }
    }

    private static int number(String s) {
        try {
            return Integer.parseInt(s == null ? "" : s.strip());
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
