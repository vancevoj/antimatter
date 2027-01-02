package rip.antimatter.bench;

import rip.antimatter.client.BenchmarkScreen;
import rip.antimatter.core.Log;
import rip.antimatter.early.*;
import rip.antimatter.frame.FrameTimeline;
import rip.antimatter.frame.GpuTimer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiDisconnected;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.server.integrated.IntegratedServer;
import org.lwjgl.opengl.Display;
import org.lwjgl.opengl.GL11;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;

/** A private, marked, disposable singleplayer world. Only measure complete, uninterrupted scenes. */
public final class Bench {
    private static final long SEED = 20261215L, SECOND = 1_000_000_000L;
    /** One stretch of a run. {@code row}: the line of the result it belongs to, null: nothing is measured. {@code phase}: what the site calls it. */
    static final class Test {
        private final String row;
        private final String phase;
        private final Stage stage;
        private final int seconds;
        private final boolean pack;

        public Test(String row, String phase, Stage stage, int seconds, boolean pack) {
            this.row = row;
            this.phase = phase;
            this.stage = stage;
            this.seconds = seconds;
            this.pack = pack;
        }

        public String row() { return row; }
        public String phase() { return phase; }
        public Stage stage() { return stage; }
        public int seconds() { return seconds; }
        public boolean pack() { return pack; }

        @Override public boolean equals(Object value) {
            if (value == this) return true;
            if (!(value instanceof Test)) return false;
            Test that = (Test) value;
            return java.util.Objects.equals(this.row, that.row)
                    && java.util.Objects.equals(this.phase, that.phase)
                    && java.util.Objects.equals(this.stage, that.stage)
                    && this.seconds == that.seconds
                    && this.pack == that.pack;
        }

        @Override public int hashCode() {
            return java.util.Objects.hash(this.row, this.phase, this.stage, this.seconds, this.pack);
        }

        String words() {
            return row == null ? "Warming Up" : row;
        }
    }

    /** This client has no file packs. Keep the two unshaded laps. */
    static List<Test> plan(boolean shaders) {
        ArrayList<Test> out = new ArrayList<Test>();
        int lap = 30;
        out.add(new Test(null, null, Stage.FLIGHT, 15, false));
        out.add(new Test("World Flight", "automatic", Stage.FLIGHT, lap, false));
        out.add(new Test("World Flight", "repeat", Stage.FLIGHT, lap, false));
        out.add(new Test("Crowd", null, Stage.CROWD, 15, false));
        out.add(new Test("Storage Room", null, Stage.STORAGE, 15, false));
        out.add(new Test("New Land", null, Stage.NEW_LAND, 20, false));

        return out;
    }

    /** About how long a run takes, in minutes. */
    public static int minutes(boolean shaders) {
        int s = 15;
        for (Test t : plan(shaders)) s += t.seconds + t.stage.settle;
        return Math.round(s / 60f);
    }


    private enum State { OPEN, ENTER, SETTLE, MEASURE, CLOSING }
    private static volatile Bench run;
    private static boolean recovered;
    private static String home;
    private static Result last;
    private static Surface surface;
    private State state = State.OPEN;
    private final List<Test> plan = plan(false);
    private final List<GlowBench.Row> rows = new ArrayList<>();
    private final CompletableFuture<String> cpu = CompletableFuture.supplyAsync(Bench::processor);
    private BenchGame.Limits limits;
    private TrialWorld world;
    private IntegratedServer server;
    private volatile Thread trialThread;
    private boolean wroteNotes;
    private volatile java.util.concurrent.FutureTask<Void> preparing;
    private long nextSceneCheck;
    private boolean sceneReady;

    /** This version has no task queue. Only the matching local trial can take this work. */
    public static void startScene(IntegratedServer local) {
        Bench current = run;
        if (current == null || current.server != local) return;
        java.util.concurrent.FutureTask<Void> stage = current.preparing;
        if (stage != null && !stage.isDone()) stage.run();
    }
    private Report report;
    private Report.Load load;
    private Samples lap, row;
    private int at = -1;
    private long since, previous;
    private double firstLap;
    private boolean again, stop, paused, skipFrame, restless, complete;
    private String problem;

    private Bench() {}
    public static boolean running() { return run != null; }
    public static boolean measuring() { return run != null && run.state == State.MEASURE && !run.paused; }
    public static boolean inTrial() { return run != null && run.server != null; }
    public static Result last() { return last; }

    public static void start() {
        if (run == null) run = new Bench();
    }
    public static void go() { if (run != null) run.again = true; }
    public static void stop() { if (run != null) run.stop = true; }
    public static boolean back(Minecraft mc) {
        String id = home;
        home = null;
        if (id == null || mc.theWorld != null || !Files.isDirectory(BenchGame.saves(mc).resolve(id))) return false;
        mc.launchIntegratedServer(id, id, null);
        return true;
    }
    public static String words() {
        Bench b = run;
        if (b == null || b.at < 0 || b.paused || b.state == State.CLOSING) return null;
        return b.state == State.MEASURE ? null : b.plan.get(b.at).words();
    }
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


    public static void draw() {
        if (!inTrial() || run.paused) return;
        if (surface == null) surface = new Surface();
        surface.begin(Minecraft.getMinecraft());
        try { GlowBench.progress(surface, words(), part(), surface.guiWidth()); }
        finally { surface.end(); }
    }

    private static Path notes() {
        return Minecraft.getMinecraft().mcDataDir.toPath().resolve(".antimatter/benchmark/restore.properties");
    }

    public static void tick(Minecraft mc) {
        Bench b = run;
        if (b == null) {
            if (!recovered && mc.theWorld == null && mc.currentScreen instanceof GuiMainMenu) {
                recovered = true;
                recover(mc);
            }
            return;
        }
        // This older client displays its inventory hint permanently in a fresh world.
        if (b.server != null && mc.getIntegratedServer() == b.server && mc.guiAchievement != null)
            mc.guiAchievement.clearAchievements();
        try { b.step(mc); }
        catch (Exception | LinkageError error) {
            Log.error("The benchmark stopped", error);
            b.close(mc, false, "The benchmark ran into a problem and stopped, details are in the log.");
        }
    }

    private void step(Minecraft mc) throws Exception {
        long now = System.nanoTime();
        if (state == State.CLOSING) {
            // In this client isServerStopped() turns true before stopServer flushes the chunks.
            if (!closed() && now - since < 15 * SECOND) return;
            finish(mc);
            return;
        }
        if (stop) { close(mc, false, null); return; }
        if (state == State.OPEN) {
            if (since == 0) { since = now; return; }
            if (mc.theWorld != null) {
                home = BenchGame.own(mc);
                BenchGame.leave(mc);
            }
            limits = BenchGame.limits(mc);
            world = TrialWorld.make(BenchGame.saves(mc));
            if (Files.exists(notes())) throw new IOException("Previous benchmark still needs cleanup");
            Files.createDirectories(notes().getParent());
            Properties p = new Properties();
            p.setProperty("vsync", Boolean.toString(limits.vsync()));
            p.setProperty("maxFps", Integer.toString(limits.maxFps()));
            p.setProperty("world", world.id);
            p.setProperty("word", world.word);
            try (Writer out = Files.newBufferedWriter(notes(), StandardOpenOption.CREATE_NEW)) {
                p.store(out, "Settings before the benchmark");
            }
            wroteNotes = true;
            BenchGame.create(mc, world.id, SEED);
            state = State.ENTER;
            since = System.nanoTime();
            return;
        }
        if (state == State.ENTER) {
            // Before the first local join packet 1.7.10 replaces the dismissed screen with its title.
            // Only a title with no running integrated world means the connection has actually closed.
            boolean atTitle = mc.currentScreen instanceof GuiMainMenu
                    && (mc.getIntegratedServer() == null || !mc.getIntegratedServer().isServerRunning());
            if (atTitle || mc.currentScreen instanceof GuiDisconnected || now - since > 300 * SECOND) {
                close(mc, false, "The world for the benchmark could not be opened.");
                return;
            }
            if (mc.currentScreen != null || mc.theWorld == null || mc.thePlayer == null || mc.getIntegratedServer() == null) return;
            if (!world.id.equals(BenchGame.own(mc)) || TrialWorld.found(BenchGame.saves(mc), world.id, world.word) == null)
                throw new IOException("The benchmark world changed");
            server = mc.getIntegratedServer();
            BenchGame.limits(mc, BenchGame.Limits.NONE);
            report = new Report(mc, cpu.getNow("unknown"));
            report.limits(limits, BenchGame.limits(mc));
            next(mc, 0);
            return;
        }
        if (mc.theWorld == null || mc.thePlayer == null || mc.getIntegratedServer() != server) {
            close(mc, false, "The world of the benchmark was closed.");
            return;
        }
        if (paused) {
            if (!again) return;
            again = paused = false;
            mc.displayGuiScreen(null);
            next(mc, at);
            return;
        }
        if (mc.currentScreen != null || !Display.isActive()) {
            paused = true;
            if (mods != null) mods.end();
            mc.displayGuiScreen(BenchmarkScreen.paused());
            return;
        }
        if (preparing != null) {
            if (!preparing.isDone()) return;
            preparing.get();
            preparing = null;
            since = now;
        }
        Test t = plan.get(at);
        if (state == State.SETTLE) {
            // The local server finishes its work before the client receives the new chunks and mobs.
            if (!sceneReady) {
                if (now < nextSceneCheck) return;
                nextSceneCheck = now + SECOND / 10;
                if (!BenchGame.visible(mc, t.stage)) {
                    if (now - since > 45 * SECOND) throw new IOException("The benchmark scene did not finish loading.");
                    return;
                }
                sceneReady = true;
                since = now;
            }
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
            skipFrame = true;
            previous = since = System.nanoTime();
            state = State.MEASURE;
            return;
        }
        if (now - since < t.seconds * SECOND) return;
        report.look(mc);
        if (t.row != null) {
            report.test(t.row, t.phase, false, lap, load, causes, mods, 0);
            row.append(lap);
            if ("automatic".equals(t.phase)) firstLap = lap.average();
            if ("repeat".equals(t.phase)) restless = differ(firstLap, lap.average());
            if (at + 1 >= plan.size() || first(at + 1))
                rows.add(new GlowBench.Row(t.row, false, row.average(), row.low(100), row.usual(), row.peaks()));
        }
        if (at + 1 < plan.size()) next(mc, at + 1);
        else close(mc, true, null);
    }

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
        boolean repeated = at == i && i > 0;
        at = i;
        Test t = plan.get(i);
        List<String> all = new ArrayList<>();
        if (i == 0) all.addAll(Stage.QUIET);
        if (i > 0) all.addAll(plan.get(repeated ? i : i - 1).stage.clear());
        all.addAll(t.stage.build());
        double[] e = t.stage.eye(0);
        final IntegratedServer local = server;
        preparing = new java.util.concurrent.FutureTask<>(() -> {
            if (!world.id.equals(local.getFolderName()) || local.getPublic()) throw new IllegalStateException("Not a private trial");
            trialThread = Thread.currentThread();
            if (i == 0) {
                local.worldServerForDimension(0).getGameRules().setOrCreateGameRule("sendCommandFeedback", "false");
                local.worldServerForDimension(0).getGameRules().setOrCreateGameRule("logAdminCommands", "false");
            }
            if (t.stage == Stage.STORAGE || t.stage == Stage.CROWD)
                for (int x = 0; x < 2; x++) for (int z = -1; z < 2; z++) local.worldServerForDimension(0).getChunkFromChunkCoords(x, z);
            for (Object entry : local.getConfigurationManager().playerEntityList) {
                net.minecraft.entity.player.EntityPlayerMP player = (net.minecraft.entity.player.EntityPlayerMP) entry;
                player.capabilities.isFlying = true;
                player.playerNetServerHandler.setPlayerLocation(e[0], e[1], e[2], (float) e[3], (float) e[4]);
                local.getConfigurationManager().serverUpdateMountedMovingPlayer(player);
            }
            for (String command : all) BenchGame.command(local, command);
        }, null);
        sceneReady = false;
        nextSceneCheck = 0;
        since = System.nanoTime();
        state = State.SETTLE;
    }
    public static void beforeFrame() {
        Bench b = run;
        if (b == null || b.at < 0 || b.paused || b.stop || b.state == State.CLOSING) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.thePlayer == null || mc.theWorld == null || mc.getIntegratedServer() != b.server) return;
        BenchGame.eye(mc, b.plan.get(b.at).stage.eye(b.state == State.MEASURE ? (System.nanoTime() - b.since) / 1e9 : 0));
    }

    private Causes causes;
    private ModTime mods;
    private long worked, collections, timed;

    /** What this frame waited for, as far as the numbers tell. */
    private void why(long ns) {
        long cpu = Report.Load.thread(), gc = Report.Load.gc(false);
        causes.frame(FrameTimeline.frameIndex(), ns, worked < 0 || cpu < 0 ? -1 : cpu - worked, gc != collections, Math.max(0, System.nanoTime() - FrameTimeline.submitted()));
        worked = cpu;
        collections = gc;
        long sample = GpuTimer.lastSampleFrame();
        if (sample == timed) return;
        timed = sample;
        causes.graphics(sample, (long) GpuTimer.lastGpuTime());
    }

    /** A picture was handed to the screen, {@code ns} after the one before. */
    public static void presented() {
        Bench b = run;
        if (b == null || b.state != State.MEASURE || b.paused || b.stop) return;
        long now = System.nanoTime(), ns = now - b.previous;
        b.previous = now;
        if (b.skipFrame) {   // it began before the test did
            b.skipFrame = false;
            return;
        }
        Test t = b.plan.get(b.at);
        if (b.lap.nanos() >= t.seconds * SECOND) return;
        b.lap.add(ns);
        b.why(ns);
    }


    private boolean restored;
    private void close(Minecraft mc, boolean successful, String issue) {
        if (mods != null) mods.end();
        complete = successful;
        problem = issue;
        state = State.CLOSING;
        since = System.nanoTime();
        if (world != null && world.id.equals(BenchGame.own(mc))) {
            if (server == null) server = mc.getIntegratedServer();
            BenchGame.leave(mc);
        }
        if (limits != null) {
            BenchGame.limits(mc, limits);
            mc.gameSettings.saveOptions();
            restored = true;
        }
    }

    private boolean closed() {
        if (server == null) return true;
        Thread worker = trialThread;
        return worker != null && worker != Thread.currentThread() && !worker.isAlive();
    }

    private void finish(Minecraft mc) {
        run = null;
        boolean stopped = closed();
        boolean removed = world == null || stopped && world.remove();
        if (wroteNotes && removed && restored) forget();
        if (!complete) {
            if (mc.theWorld == null) mc.displayGuiScreen(BenchmarkScreen.start(new GuiMainMenu(), problem));
            return;
        }
        last = result(mc, removed);
        mc.displayGuiScreen(BenchmarkScreen.result(last));
    }

    private static void forget() {
        try { Files.deleteIfExists(notes()); }
        catch (IOException e) { Log.warn("Cannot remove benchmark recovery settings: " + e); }
    }

    private static void recover(Minecraft mc) {
        if (!Files.isRegularFile(notes(), LinkOption.NOFOLLOW_LINKS)) return;
        try (Reader reader = Files.newBufferedReader(notes())) {
            Properties p = new Properties();
            p.load(reader);
            TrialWorld trial = TrialWorld.found(BenchGame.saves(mc), p.getProperty("world"), p.getProperty("word"));
            int cap = Integer.parseInt(p.getProperty("maxFps", "-1"));
            if (cap >= 10 && cap <= 1000) {
                BenchGame.limits(mc, new BenchGame.Limits(Boolean.parseBoolean(p.getProperty("vsync")), cap));
                mc.gameSettings.saveOptions();
            }
            if (trial == null || trial.remove()) forget();
        } catch (IOException | RuntimeException error) { Log.warn("Cannot restore benchmark settings: " + error); }
    }

    private Result result(Minecraft mc, boolean removed) {
        Result r = new Result();
        r.rows.addAll(rows);
        String loader = Report.loader().equals("forge") ? "Forge" : "no mod loader";
        r.line = "Minecraft " + BenchGame.version() + ", " + loader + ", Antimatter " + Report.version("antimatter").replace(BenchGame.version() + "-", "");
        r.facts.add(new String[]{"Processor", clean(cpu.getNow("Unknown"))});
        r.facts.add(new String[]{"Graphics", clean(GL11.glGetString(GL11.GL_RENDERER))});
        r.facts.add(new String[]{"Graphics API", BenchGame.api()});
        r.facts.add(new String[]{"Memory", Math.round(HardwareDefaults.totalRam() / 1073741824.0) + " GB, " + String.format(Locale.ROOT, "%.1f", Runtime.getRuntime().maxMemory() / 1073741824.0) + " GB for Minecraft"});
        r.facts.add(new String[]{"System", clean(System.getProperty("os.name"))});
        r.facts.add(new String[]{"Resolution", mc.displayWidth + " x " + mc.displayHeight});
        r.facts.add(new String[]{"Render Distance", mc.gameSettings.renderDistanceChunks + " chunks"});
        r.facts.add(new String[]{"Distant Land", GameOptions.flag("terrain.distantLand", false) ? "On" : "Off"});
        r.facts.add(new String[]{"Preset", report.preset()});
        r.facts.add(new String[]{"Quality", quality(BenchGame.quality(mc))});
        r.facts.add(new String[]{"Shaders", "None"});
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
        ArrayList<String[]> out = new ArrayList<String[]>();
        out.add(new String[]{"World Flight", "There and back over the same land"});
        out.add(new String[]{"Crowd", "256 animals and villagers"});
        out.add(new String[]{"Storage Room", "512 chests, signs, heads and banners"});
        out.add(new String[]{"New Land", "Land that is generated on the way"});
        return out;
    }

    private static String clean(String s) {
        String t = s.replaceAll("\\((R|TM|tm|r)\\)", "").replaceAll("^\\d+x ", "").replaceAll("(?i) +@ .*", "").replaceAll("(?i)\\b(CPU|processor|\\d+-core)\\b", "").replaceAll("/PCIe.*", "").replaceAll(" {2,}", " ").trim();
        return t.isEmpty() ? "Unknown" : t;
    }


    private static String processor() {
        try (java.util.stream.Stream<String> lines = Files.lines(Paths.get("/proc/cpuinfo"))) {
            return lines.filter(l -> l.startsWith("model name")).map(l -> l.substring(l.indexOf(':') + 1).trim()).findFirst().orElse("Unknown");
        } catch (IOException | RuntimeException other) {
            return System.getenv().getOrDefault("PROCESSOR_IDENTIFIER", "Unknown");
        }
    }
}
