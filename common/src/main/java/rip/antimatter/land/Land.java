package rip.antimatter.land;

import rip.antimatter.bench.Bench;
import rip.antimatter.core.Config;
import rip.antimatter.core.Feature;
import rip.antimatter.core.Guard;
import rip.antimatter.core.Log;
import rip.antimatter.early.HardwareDefaults;
import rip.antimatter.frame.FrameTimeline;
import rip.antimatter.shading.Shaders;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.entity.Entity;
import net.minecraft.server.integrated.IntegratedServer;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.storage.WorldInfo;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/** One client dimension. Only the game thread sees live chunks, chooses views and touches OpenGL. */
public final class Land {
    public interface Sections { net.minecraft.client.renderer.WorldRenderer[] am$sections(); }
    private static Land current;
    private final WorldClient world;
    private final int dimension;
    private final LandSeed.Recipe recipe;
    private final LandFiles files;
    private final LandStore store;
    private final LandLook looks;
    private final Path home;
    private final LandPace pace;
    private final LandDraw graphics = new LandDraw();
    private final LandWorker[] workers;
    private final AtomicInteger alive = new AtomicInteger();
    private final BlockingQueue<Long> wants = new ArrayBlockingQueue<>(96);
    private final BlockingQueue<Made> finished = new ArrayBlockingQueue<>(16);
    private final Set<Long> busy = Collections.newSetFromMap(new ConcurrentHashMap<Long, Boolean>());
    private final Set<Long> stale = Collections.newSetFromMap(new ConcurrentHashMap<Long, Boolean>());
    private final BlockingQueue<LandSample> seen = new ArrayBlockingQueue<>(24);
    private final LinkedHashMap<Long, Long> pending = new LinkedHashMap<>();
    private final Map<Long, Chunk> read = new HashMap<>();
    private volatile boolean closed, unavailable;
    private volatile int active, pause;
    private volatile Throwable error;
    private long choiceAt, tick, revision = -1;
    private int scan;
    private LandView.Choice view = LandView.Choice.NOTHING;
    private volatile int captured, built;
    /** What is looked at closely, and whether that is another part than in the last choice. */
    private LandScope scope;
    /** How far one sees now ({@link LandPace#glide}). */
    private double edge;
    private final int scopeMost;

    private Land(Minecraft mc, WorldClient level) {
        world = level;
        LandWorld.sample(mc);
        dimension = mc.thePlayer.dimension;
        IntegratedServer own = mc.getIntegratedServer();
        String key = null;
        LandSeed.Recipe candidate = null;
        if (own != null && own.getEntityWorld() != null) {
            WorldInfo info = own.getEntityWorld().getWorldInfo();
            candidate = new LandSeed.Recipe(info.getSeed(), dimension, info.getTerrainType(), info.getGeneratorOptions(), info.isMapFeaturesEnabled());
            key = "own/" + own.getFolderName() + "/" + candidate.seed + "/" + candidate.type.getWorldTypeName() + "/" + candidate.options;
            if (!candidate.allowed()) candidate = null;
        } else if (mc.getCurrentServerData() != null) {
            key = "seen/" + mc.getCurrentServerData().serverIP;
        }
        recipe = candidate;
        home = key == null ? null : mc.mcDataDir.toPath().resolve("antimatter").resolve("land")
                .resolve(UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)).toString()).resolve(Integer.toString(dimension));
        files = new LandFiles(home, recipe != null, dimension == -1);
        looks = recipe == null || dimension != 0 || home == null ? null : new LandLook(home.resolve("colors"), false);
        Runtime rt = Runtime.getRuntime();
        int threads = rt.availableProcessors();
        long heap = rt.maxMemory();
        store = new LandStore(files, (int) Math.max(768, Math.min(6144, heap >> 20)));
        boolean shared = HardwareDefaults.previewKind() == HardwareDefaults.GpuKind.INTEGRATED;
        pace = Shaders.active() ? LandPace.forPack(shared, threads, heap) : LandPace.forCard(shared, 0, threads, heap);
        LandWish.tell(pace);
        scopeMost = (shared ? 512 : 1536) / (Shaders.active() ? 2 : 1);
        if (own != null && own.getEntityWorld() != null && dimension != -1) {
            java.io.File files = own.getEntityWorld().getSaveHandler().getWorldDirectory();
            graphics.focus = new LandFocus(dimension == 0 ? files : new java.io.File(files, "DIM" + dimension), dimension == 0, shared);
        }
        active = Math.max(1, pace.workers());
        workers = new LandWorker[pace.workersWhileLoading()];
        alive.set(workers.length);
        for (int i = 0; i < workers.length; i++) {
            int index = i;
            workers[i] = new LandWorker(i, () -> work(index));
            workers[i].start();
        }
    }

    static final class Made {
        final long key;
        final LandVertices.Both vertices;
        Made(long key, LandVertices.Both vertices) {
            this.key = key;
            this.vertices = vertices;
        }
    }

    private void work(int index) {
        try {
            LandMesher mesher = new LandMesher();
            LandReader reader = new LandReader();
            LandWorld colors = new LandWorld();
            LandStore.Maker maker = LandStore.NONE;
            if (recipe != null) {
                try {
                    LandSeed own = new LandSeed(recipe);
                    own.looks = looks;
                    maker = own;
                }
                catch (RuntimeException | LinkageError failure) {
                    unavailable = true;
                    Log.warn("Distant Land keeps only explored terrain here: " + failure);
                }
            }
            int reads = 0;
            long saved = System.nanoTime(), lifted = saved;
            int[] blocks = new int[256];
            LandModels[] models = new LandModels[1];
            LandFocus focus = graphics.focus;
            while (!closed) {
                if (index == 0) {
                    // Keep up with the real world when one large forecast takes several frames.
                    for (int n = 0; n < 6; n++) {
                        LandSample sample = seen.poll();
                        if (sample == null) break;
                        long[] columns = sample.columns(colors, reader);
                        if (looks != null) sample.learn(looks, columns);
                        store.seen(sample.x, sample.z, columns, stale::add);
                        reads++;
                        captured++;
                    }
                    long now = System.nanoTime();
                    if (reads > 0 && (reads >= 64 || now - lifted >= 900000000L)) {
                        store.lift(stale::add);
                        reads = 0;
                        lifted = now;
                    }
                    if (now - saved > 12000000000L) {
                        files.save();
                        if (looks != null) looks.save();
                        saved = now;
                    }
                }
                if (index >= active) {
                    Thread.sleep(index == 0 ? 8 : 55);
                    continue;
                }
                // What somebody looks at comes first, but the land behind it goes on too.
                if (focus != null && (index & 1) == 0 && focus.work(models)) continue;
                Long key = wants.poll(index == 0 ? (seen.isEmpty() ? 12 : 0) : 40, TimeUnit.MILLISECONDS);
                if (key == null) continue;
                try {
                    long[] columns;
                    try { columns = store.withRim(key, maker); }
                    catch (CancellationException stop) { throw stop; }
                    catch (RuntimeException | LinkageError failure) {
                        if (maker == LandStore.NONE) throw failure;
                        Log.warn("Distant Land will use explored terrain: " + failure
                                + (failure.getStackTrace().length == 0 ? "" : " at " + failure.getStackTrace()[0]));
                        unavailable = true;
                        maker = LandStore.NONE;
                        columns = store.withRim(key, maker);
                    }
                    LandMesher.Mesh mesh = mesher.mesh(key, columns);
                    LandVertices.Both data = LandVertices.make(mesh, columns, false, dimension == -1 ? 0 : 15, blocks);
                    finished.put(new Made(key, data));
                    if (pause > 0) Thread.sleep(pause);
                } catch (Throwable problem) {
                    busy.remove(key);
                    throw problem;
                }
            }
        } catch (InterruptedException | CancellationException stopped) {
            if (!closed) error = stopped;
        } catch (Throwable problem) {
            error = problem;
        } finally {
            if (alive.decrementAndGet() == 0) {
                Thread.interrupted();
                try {
                    LandSample last;
                    LandReader reader = new LandReader();
                    LandWorld colors = new LandWorld();
                    while ((last = seen.poll()) != null)
                        store.seen(last.x, last.z, last.columns(colors, reader), k -> {});
                    store.lift(k -> {});
                    files.save();
                    if (looks != null) looks.save();
                    LandFiles.trim(home, 512L << 20);
                } catch (RuntimeException problem) {
                    Log.warn("Could not keep distant land: " + problem);
                }
            }
        }
    }

    private static long key(int x, int z) { return (long) x << 32 | z & 0xffffffffL; }

    public static void touched(WorldClient level, int x, int z) {
        Land l = current;
        if (l != null && l.world == level && l.pending.size() < 4096) {
            l.pending.put(key(x, z), System.nanoTime() + 350000000L);
        }
    }

    public static void leaving(WorldClient level, int x, int z) {
        Land l = current;
        if (l == null || l.world != level) return;
        long id = key(x, z);
        if (l.pending.remove(id) != null || !l.read.containsKey(id)) l.copy(x, z, true);
        l.read.remove(id);
    }

    private boolean copy(int x, int z, boolean changed) {
        if (seen.remainingCapacity() == 0) return false;
        Chunk chunk = world.getChunkProvider().provideChunk(x, z);
        long id = key(x, z);
        if (chunk == null || chunk.isEmpty() || !changed && read.get(id) == chunk) return false;
        if (!seen.offer(LandSample.seen(chunk, dimension))) return false;
        read.put(id, chunk);
        return true;
    }

    private void observe(long now, Entity eye, int chunks) {
        if (seen.remainingCapacity() == 0 || now < tick) return;
        tick = now + 8000000L;
        Iterator<Map.Entry<Long, Long>> it = pending.entrySet().iterator();
        for (int i = 0; it.hasNext() && i < 20; i++) {
            Map.Entry<Long, Long> item = it.next();
            if (now < item.getValue()) continue;
            long id = item.getKey();
            it.remove();
            if (copy((int) (id >> 32), (int) id, true)) return;
        }
        int r = Math.min(34, chunks + 2), side = 2 * r + 1;
        for (int i = 0; i < 16; i++) {
            int point = scan++ % (side * side);
            if (scan >= 1 << 26) scan = 0;
            if (copy(eye.chunkCoordX + point % side - r, eye.chunkCoordZ + point / side - r, false)) return;
        }
    }

    private void request(long key) {
        if (busy.add(key)) {
            boolean refresh = stale.remove(key);
            if (!wants.offer(key)) {
                busy.remove(key);
                if (refresh) stale.add(key);
            }
        }
    }

    private void choose(Minecraft mc, Entity eye, double x, double y, double z, long now) {
        int near = mc.gameSettings.renderDistanceChunks << 4;
        double yaw = Math.toRadians(eye.rotationYaw);
        double reach = mc.displayHeight / (2 * Math.tan(Math.toRadians(mc.gameSettings.fovSetting) / 2) * pace.pixels());
        int range = pace.range();
        LandView.Eye sight = new LandView.Eye(x, y, z, -Math.sin(yaw), Math.cos(yaw), reach, range, near, 0, scope);
        view = LandView.choose(sight, graphics);
        if (graphics.focus != null) graphics.focus.look(now, scope, view.draw(), graphics, x, y, z, mc.gameSettings.renderDistanceChunks);
        graphics.keep(view.draw(), view.wanted());
        // Discard work that is still queued when the view moved. Started jobs
        // finish normally. Never lose the refresh of a newly observed chunk.
        for (Long queued; (queued = wants.poll()) != null;) {
            if (graphics.ready(queued)) stale.add(queued);
            busy.remove(queued);
        }
        for (long key : view.draw()) if (stale.contains(key)) request(key);
        for (long key : view.missing()) {
            if (wants.remainingCapacity() < 1) break;
            request(key);
        }
        stale.removeIf(k -> !graphics.ready(k) && !busy.contains(k));
        choiceAt = now + (scope != null ? 60000000L : view.missing().length == 0 ? 185000000L : 90000000L);
    }

    private void frame(Minecraft mc, Entity eye, double t) {
        if (error != null) throw new IllegalStateException("Distant terrain worker", error);
        long start = System.nanoTime();
        if (Config.revision() != revision) {
            revision = Config.revision();
            LandWish.tell(pace);
            choiceAt = 0;
        }
        double x = eye.lastTickPosX + (eye.posX - eye.lastTickPosX) * t;
        double y = eye.lastTickPosY + (eye.posY - eye.lastTickPosY) * t;
        double z = eye.lastTickPosZ + (eye.posZ - eye.lastTickPosZ) * t;
        observe(start, eye, mc.gameSettings.renderDistanceChunks);
        for (int i = 0; i < 4; i++) {
            Made m = finished.poll();
            if (m == null) break;
            graphics.place(m);
            busy.remove(m.key);
            built++;
            if (System.nanoTime() - start > 550000L) break;
        }
        pace.budget(rip.antimatter.early.Reaching.land(), rip.antimatter.early.Reaching.landLess());
        pace.keep(rip.antimatter.early.Reaching.keeps(rip.antimatter.early.Goal.LAND_DISTANCE), rip.antimatter.early.Reaching.keeps(rip.antimatter.early.Goal.LAND_DETAIL));
        LandScope before = scope;
        scope = graphics.scope(mc.displayHeight, mc.gameSettings.fovSetting, scopeMost, before);
        if ((scope == null) != (before == null)) choiceAt = 0;
        pace.hold(scope != null);
        long interval = FrameTimeline.lastInterval();
        edge = LandPace.glide(view.draw().length == 0 ? 0 : edge, pace.range(), interval);
        if (graphics.focus != null) graphics.focus.place(graphics, System.nanoTime(), LandModels.ANYWHERE ? 400000L : 1500000L);
        if (start >= choiceAt) choose(mc, eye, x, y, z, start);
        long draw = System.nanoTime();
        if (view.draw().length > 0) graphics.draw(mc, view.draw(), x, y, z, (float) t, (int) edge, dimension, pace.twice());
        long frame = rip.antimatter.early.Reaching.frame(interval);
        if (frame > 0) pace.frame(start, frame, System.nanoTime() - draw, view.missing().length > 0);
        active = rip.antimatter.frame.Workers.land(pace.workers());
        pause = pace.pause();
    }

    public static void draw(Minecraft mc, Entity eye, double t) {
        try {
            if (!Feature.DISTANT_LAND.on() || mc.theWorld == null || mc.thePlayer == null || eye == null || Bench.inTrial()) {
                stop();
                return;
            }
            if (current != null && current.world != mc.theWorld) stop();
            if (Feature.INDOOR_LOD.on() && rip.antimatter.visual.Room.hidden()
                    && !rip.antimatter.shading.Shaders.active()) return;
            if (current == null) current = new Land(mc, mc.theWorld);
            current.frame(mc, eye, t);
        } catch (Throwable failure) {
            Guard.fail(Feature.DISTANT_LAND, "draw distant land", failure);
            stop();
        }
    }

    /** Real chunks far away are shown: everything in them that moves is seen. */
    public static boolean closely() { return LandFocus.moving(); }

    public static int range() { return current == null ? 0 : (int) current.edge; }

    /** The land is drawn twice now and then: what frames cost says nothing about the rest of the game then. */
    public static boolean measuring() { return current != null && current.pace.measuring(); }

    /** What the land costs the graphics card in a frame, in nanoseconds. */
    public static double cost() { return current == null ? 0 : current.pace.cost(); }
    public static void light(int[] table) {
        if (table != null && table.length >= 256) {
            LandDraw.surface = table[240];
            LandDraw.ambient = table[0];
            LandDraw.table = table;
        }
    }

    public static boolean visible() { return current != null && current.graphics.drawn > 0; }

    public static void stop() {
        Land l = current;
        if (l == null) return;
        current = null;
        l.closed = true;
        for (LandWorker worker : l.workers) worker.interrupt();
        l.graphics.close();
        l.read.clear();
        l.pending.clear();
    }
}
