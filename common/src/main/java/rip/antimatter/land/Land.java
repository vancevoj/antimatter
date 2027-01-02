package rip.antimatter.land;

import rip.antimatter.api.LandBridge;
import rip.antimatter.api.ShaderBridge;
import rip.antimatter.client.Reaching;
import rip.antimatter.core.Config;
import rip.antimatter.core.Feature;
import rip.antimatter.core.Guard;
import rip.antimatter.core.Log;
import rip.antimatter.machine.Machine;
import rip.antimatter.early.HardwareDefaults;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Distant land: the world goes on behind the real chunks, as a picture made of large rectangles. In an own world it is
 * computed from the seed, everywhere it is what was seen before, kept on disk. One switch turns it on. How fine it is, how far it
 * goes and how many threads make it follows from what it costs on this computer (LandPace).
 *
 * <p>The render thread only places finished pieces, tests them against the view and hands one list to the graphics card.
 * Everything else happens on threads of its own, which rest whenever the frames show that they are in the way.
 */
public final class Land {
    static String save;

    public static void opening(String id) {
        save = id;
    }

    private static final long MB = 1L << 20;
    private static final int UPLOADS_WAITING = 192, IN_A_HURRY = 1024;
    /**
     * Made and ended by the thread that ticks, drawn by the one that draws: on 26.3 those can be two. So whatever
     * belongs to the graphics card is given back by the drawing thread, at the start of its next frame.
     */
    private static volatile Land now;
    private static final ConcurrentLinkedQueue<Runnable> retired = new ConcurrentLinkedQueue<>();
    private static volatile boolean showing;
    private static volatile float end;
    private static volatile float up;
    private static ClientLevel refused;

    // ---- what is known about this world, however it is drawn
    final LandHome home;
    private final LandWorld world;
    private final LandStore store;
    private final LandMask mask;
    private final LandServer.Source server;

    /** Not null: a shader pack draws the land, and gets it as meshes. */
    final LandBridge.Painter painter;
    private final LandPace pace;
    /** Null when a shader pack draws. */
    private final LandDraw draw;
    private final LandList list = new LandList();
    /** The real chunks where somebody looks closely, and those of this frame, near to far. */
    final LandFocus focus;
    private LandFocus.Near[] close = new LandFocus.Near[0];
    private int closeCount;

    // ---- shared with the workers
    private final Map<Long, LandPiece> pieces = new ConcurrentHashMap<>();
    private final Set<Long> claimed = ConcurrentHashMap.newKeySet(), redo = ConcurrentHashMap.newKeySet();
    /** A finished piece. {@code corners}: only for a shader pack. */
    private record Made(LandMesher.Mesh mesh, LandVertices.Both corners) {
    }

    private final ConcurrentLinkedQueue<Made> made = new ConcurrentLinkedQueue<>();
    private final AtomicInteger waiting = new AtomicInteger(), next = new AtomicInteger();
    // for the numbers: pieces made, the time they took, and the part of it that went into finding their columns
    private final AtomicInteger makes = new AtomicInteger();
    private final AtomicLong makeTime = new AtomicLong(), columnTime = new AtomicLong();
    private final AtomicBoolean lookAgain = new AtomicBoolean(), choosing = new AtomicBoolean();
    private volatile LandView.Eye eye;
    private volatile LandView.Choice choice = LandView.Choice.NOTHING;
    volatile int workers, pause;
    /** The frame of the last choice. */
    private volatile long chosen;
    /** Its pieces have left the graphics card, whatever is still made for it goes nowhere. */
    private volatile boolean gone;
    /** After a switch, until all of its pieces are there: everything is known already, so it is made and shown as fast as possible. */
    private volatile boolean hurry;

    // ---- the thread that draws
    private LandView.Choice shown = LandView.Choice.NOTHING;
    private LandPiece[] visible = new LandPiece[0];
    private double choiceX = Double.NaN, choiceY, choiceZ, choicePixels;
    private int choiceRange, coveredFor = -1;
    /** What is looked at closely in this frame and since when, or null. And how many pieces it may have: fewer once the memory was full. */
    private volatile LandScope scope;
    private volatile long scopeSince;
    private int scopeMost;
    private boolean scopeTurned;
    /** For a shader pack: what all meshes took when it began. Whoever wants the finest land as far as it goes has more than the usual most already. */
    private long scopeRoom;
    /** How far one sees now ({@link LandPace#glide}), 0: nothing was seen yet. */
    private volatile double seen;
    private int rangeBefore;
    private double pixelsBefore;
    private volatile long paceChanged;
    private long lastChoice, frame, lastPrepare, spent, wentWrong, hurryEnd;
    private volatile boolean arrived;
    private final Matrix4f listFor = new Matrix4f();
    private double listX, listY, listZ;
    private long listWindow;
    private boolean listFresh;
    /** For a shader pack: the pieces in view, near to far, and the eye's chunk. */
    private LandPiece[] inView = new LandPiece[0];
    private int inViewCount, eyeChunkX, eyeChunkZ;
    private volatile long meshBytes;
    /** For the log: since when it is shown, and what had been made until then. */
    private long since, timeBefore;
    private int makesBefore, computedBefore;
    private boolean complete;

    /** @param before the land that somebody else drew until now, null when the land has just been opened */
    Land(LandHome home, LandBridge.Painter painter, LandPace pace, Land before) {
        this.home = home;
        this.painter = painter;
        this.pace = pace;
        draw = painter == null ? new LandDraw() : null;
        world = home.world;
        store = home.store;
        mask = home.mask;
        server = home.server;
        focus = new LandFocus(world, painter);
        workers = 1;
        count(System.nanoTime());
        LandView.Eye e = before == null ? null : before.eye;
        if (e == null) return;
        // The first picture with a pack takes seconds, in which no frame asks for anything. The place is known: the pieces can be there when it comes.
        workers = pace.workersWhileLoading();
        hurry = true;
        double nearer = before.pace.pixels() / pace.pixels();
        eye = new LandView.Eye(e.x(), e.y(), e.z(), e.lookX(), e.lookZ(), e.reach() * nearer, home.range(pace), e.near(), e.finest());
        lookAgain.set(true);
    }

    private void count(long start) {
        since = start;
        makesBefore = makes.get();
        timeBefore = makeTime.get();
        computedBefore = home.computed();
        complete = false;
    }

    /** It is drawn again, after somebody else has drawn the land for a while. What has changed meanwhile is in {@link #redo}. */
    void again() {
        lastPrepare = 0;
        seen = 0;
        choiceX = Double.NaN;
        coveredFor = -1;
        listFresh = false;
        arrived = true;
        count(System.nanoTime());
    }

    /** Memory on the graphics card. */
    long bytes() {
        return painter != null ? meshBytes : draw.size();
    }

    int count() {
        return pieces.size();
    }

    boolean has(long key) {
        return pieces.containsKey(key);
    }

    LandView.Eye eye() {
        return eye;
    }

    /** The columns of this piece have changed. */
    void changed(long key) {
        if (pieces.containsKey(key) || claimed.contains(key)) redo.add(key);
    }

    /** Pieces have come from the server. */
    void fromServer() {
        next.set(0);
        arrived = true;
    }

    /** Everything it has on the graphics card is given back, by the thread that draws, at the start of its next frame with land. In the menu that may be hours: the runnable must not hold the world. */
    void giveBack() {
        gone = true;
        var card = draw;
        var there = pieces;
        var coming = made;
        var near = focus;
        retired.add(() -> {
            near.close();
            if (card != null) card.close();
            for (LandPiece p : there.values()) p.giveBack();
            drop(coming);
        });
    }

    private static void drop(ConcurrentLinkedQueue<Made> made) {
        for (Made m; (m = made.poll()) != null; ) if (m.corners != null) m.corners.free();
    }

    // ---- what the game's own code asks and tells

    /** Whether the land is drawn at the moment: the far plane and the fog move out with it. Any thread. */
    public static boolean showing() {
        return showing;
    }

    /** Its distance or detail has changed a moment ago, or pieces are still being made: whoever else spends the frame's time waits. */
    public static boolean changing() {
        Land l = now;
        return l != null && (l.shown.missing().length > 0 || System.nanoTime() - l.paceChanged < 8_000_000_000L || l.scope != null && System.nanoTime() - l.scopeSince < 120_000_000_000L);
    }

    /** What the land costs the graphics card in a frame, in nanoseconds, as measured last. Less than 0: there is land, and nobody knows yet. */
    public static double drawing() {
        Land l = now;
        return l == null ? 0 : l.pace.cost() > 0 ? l.pace.cost() : (l.painter != null ? l.inViewCount : l.list.size) == 0 ? 0 : -1;
    }

    /** Some of the frames draw the land twice, to measure it. */
    public static boolean measuring() {
        Land l = now;
        return l != null && l.pace.measuring();
    }

    /** How far the picture goes now, in blocks. */
    public static float end() {
        return end;
    }

    /** The higher the eye, the further it sees over the edge of the land. Coarse pieces are enough for what lies there, so it costs little. */
    private static int reach(int range, double y) {
        return (int) Math.min(65536, range + 6 * above(y));
    }

    private static float above(double y) {
        return (float) Math.max(0, y - 192);
    }

    /** How far the eye is above the world: that much of the air below it has no haze. */
    public static float up() {
        return up;
    }

    public static float farPlane(float game) {
        if (!showing) return game;
        if (!ShaderBridge.packActive()) return Math.max(game, end * 1.5f);
        // A pack that has the land in a depth of its own keeps the game's projection. For one that has it in the same depth the view ends four times as far away
        // as the land, as in the game: packs follow a mirrored ray a good part past the land's end, and at the end of the view it would find a black sky.
        LandBridge.Painter p = LandBridge.painter();
        return p != null && p.joined() ? Math.max(game, end * 4f) : game;
    }

    /** Distant land is wanted and possible where the player is. Any thread. */
    public static boolean here() {
        ClientLevel level = Minecraft.getInstance().level;
        return level != null && Feature.DISTANT_LAND.on() && !LandOthers.land() && !LandOthers.pack() && LandWorld.fits(level);
    }

    /** The player wants distant land wherever there is a horizon. Before a world is there. */
    public static boolean wished() {
        return Feature.DISTANT_LAND.on() && !LandOthers.land() && !LandOthers.pack();
    }

    public static int range() {
        Land l = now;
        return l == null ? 2048 : l.home.range(l.pace);
    }

    /** How far the picture goes now, for whoever draws it. */
    public static int seen() {
        Land l = now;
        return l == null || l.seen <= 0 ? range() : (int) l.seen;
    }

    /** What is chosen reaches as far as one sees, until the distance has become smaller. */
    private int chosenRange() {
        int range = home.range(pace);
        return seen > range * 1.02 ? Math.max(choiceRange, range) : range;
    }

    /** How wide its columns may be on the screen now, in pixels. */
    public static double pixels() {
        Land l = now;
        return l == null ? 3 : l.pace.pixels();
    }

    /** How the pack that is on wants the land, or null: the game draws, or a pack that only takes a picture. */
    private static LandBridge.Painter packs() {
        LandBridge.Painter p = LandBridge.painter();
        return p != null && ShaderBridge.packActive() && p.meshes() ? p : null;
    }

    private static boolean wanted() {
        return here() && (!ShaderBridge.packActive() || LandBridge.painter() != null);
    }

    /** Once a tick: opens and closes the land with the world and the switch. */
    public static void tick() {
        ClientLevel level = Minecraft.getInstance().level;
        LandServer.tick(Minecraft.getInstance().getConnection(), Minecraft.getInstance().getSingleplayerServer() == null && Feature.DISTANT_LAND.on());
        Land running = now;
        if (running != null && (running.home.level != level || !wanted() || running.home.elsewhere())) {
            stop();
            running = null;
        }
        if (running != null) {
            LandBridge.Painter painter = packs();
            try {
                if (running.painter != painter) now = running = running.home.show(painter);
                running.home.tick();
            } catch (Throwable t) {
                failed(t);
            }
            return;
        }
        if (level == null || level == refused || !wanted() || LandServer.pending() || !Machine.ready() || LandHome.saves()) return;
        try {
            LandWorld world = LandWorld.open(level);
            if (world == null) refused = level;
            else now = new LandHome(level, world, packs()).land();
        } catch (Throwable t) {
            failed(t);
        }
    }

    /** The land of the world that is open, or null. */
    static LandHome home() {
        Land l = now;
        return l == null ? null : l.home;
    }

    public static void stop() {
        Land l = now;
        now = null;
        showing = false;
        refused = null;
        if (l != null) l.home.close();
        if (l != null && l.home.near != null && Minecraft.getInstance().getConnection() != null) LandWorld.askChunks();
    }

    public static void failed(Throwable t) {
        Guard.fail(Feature.DISTANT_LAND, t);
        stop();
    }

    /** A chunk has arrived. */
    public static void arrived(int x, int z) {
        LandHome h = home();
        if (h != null) h.arrived(x, z);
    }

    /** A block of this chunk has changed. */
    public static void touched(int x, int z) {
        LandHome h = home();
        if (h != null) h.touched(x, z);
    }

    /** The game does not draw this chunk any more. */
    public static void gone(LevelChunk chunk) {
        LandHome h = home();
        if (h != null && chunk.getLevel() == h.level) h.gone(chunk);
    }

    public static String stats() {
        Land l = now;
        if (l == null) return "Distant land: " + (Feature.DISTANT_LAND.on() ? "waiting for a world" : "off");
        return String.format(Locale.ROOT, "Distant land: %d blocks far, columns up to %.1f pixels wide, %d pieces (%d missing), %d rectangles in %d draws, %.1f of %.0f MB, %d workers%s, %.3f ms on the processor, %.3f ms on the graphics card, %d pieces made in %.1f ms each (%.1f finding the columns)",
                l.home.range(l.pace), l.pace.pixels(), l.visible.length, l.shown.missing().length, l.list.rectangles, l.painter != null ? l.inViewCount : l.list.size, (l.painter != null ? l.meshBytes : l.draw.used()) / (double) MB,
                (l.painter != null ? l.meshBytes : l.draw.size()) / (double) MB, l.workers,
                l.pause > 0 ? " that rest " + l.pause + " times as long as they work" : "", l.spent / 1e6, l.pace.cost() / 1e6,
                l.makes.get(), l.makeTime.get() / 1e6 / Math.max(1, l.makes.get()), l.columnTime.get() / 1e6 / Math.max(1, l.makes.get()));
    }

    /** The chunks the game draws, for whoever works out where land can be seen. Null while there is no land. */
    public static LandMask mask() {
        Land l = now;
        return l == null ? null : l.mask;
    }

    // ---- one frame, on the render thread

    /** What nobody draws any more leaves the graphics card. */
    static void clear() {
        for (Runnable r; (r = retired.poll()) != null; ) r.run();
    }

    /**
     * What to draw in this frame, or null.
     *
     * @param view       projection times rotation of the eye, the eye at 0
     * @param perBlock   pixels a block covers at a distance of one block
     * @param usual      the same without a zoom ({@link LandScope#usual})
     * @param realBlocks how far the real chunks go
     * @param window     the directions in which the eye reaches the edge of the real chunks (LandWindow)
     */
    public static LandFrame frame(double x, double y, double z, double lookX, double lookZ, Matrix4fc view, double perBlock, double usual, int realBlocks, long window) {
        clear();
        Land l = now;
        if (l == null || Minecraft.getInstance().level != l.home.level) return null; // some mods draw a second world
        try {
            return l.prepare(x, y, z, lookX, lookZ, view, perBlock, usual, realBlocks, window);
        } catch (Throwable t) {
            failed(t);
            return null;
        }
    }

    /** All that the drawing needs. */
    public record LandFrame(LandDraw draw, LandList list, LandMask mask, int range, int sky, boolean twice, boolean pictures, LandFocus.Near[] close, int closes) {
    }

    /** For a shader pack, see {@link LandBridge#draw}. */
    public static boolean draw(boolean water, LandBridge.Draws to) {
        Land l = now;
        if (l == null || l.painter == null || l.inViewCount + l.closeCount == 0) return false;
        for (int n = !water && l.pace.twice() ? 2 : 1; n > 0; n--) for (int i = 0; i < l.inViewCount; i++) l.inView[i].draw(to, water, l.mask, l.eyeChunkX, l.eyeChunkZ);
        for (int i = 0; i < l.closeCount; i++) {
            LandFocus.Near n = l.close[i];
            LandBridge.Mesh m = water ? n.clear : n.solid;
            if (m != null) to.mesh(m, LandKey.x(n.key) * LandKey.SIZE, -2048, LandKey.z(n.key) * LandKey.SIZE, 0, water ? n.clears : n.solids);
        }
        return true;
    }

    private LandFrame prepare(double x, double y, double z, double lookX, double lookZ, Matrix4fc view, double perBlock, double usual, int realBlocks, long window) {
        long start = System.nanoTime();
        boolean loading = world.loading();
        if (hurry) {
            if (hurryEnd == 0) hurryEnd = start + 3_000_000_000L;
            if (complete || start > hurryEnd) hurry = false;
        }
        boolean fast = loading || hurry;
        long interval = lastPrepare == 0 ? 0 : start - lastPrepare;
        lastPrepare = start;
        frame++;
        // With VSync the time between two frames is always the same. Then it counts how long one was worked on.
        pace.budget(Reaching.land(), Reaching.landLess());
        pace.keep(Reaching.keeps(rip.antimatter.early.Goal.LAND_DISTANCE), Reaching.keeps(rip.antimatter.early.Goal.LAND_DETAIL));
        boolean turned = scope(start, view, perBlock, usual);
        LandScope closely = scope;
        pace.hold(closely != null);
        pace.frame(start, fast ? 0 : Reaching.frame(interval), spent, shown.missing().length > 0);
        if (pace.range() != rangeBefore || pace.pixels() != pixelsBefore) {
            rangeBefore = pace.range();
            pixelsBefore = pace.pixels();
            paceChanged = start;
        }
        if (home.near != null && home.near.frame(start, interval, LandWorld.frameGoal(), LandWorld.ownChunks(), server.least(), loading || !LandWorld.played() || shown.missing().length > 0 && shown.draw().length == 0)) LandWorld.askChunks();
        // Who looks closely waits for it, and little else is in the picture.
        workers = fast || closely != null && shown.missing().length > 0 ? pace.workersWhileLoading() : pace.workers();
        pause = fast ? 0 : pace.pause();

        place(start, loading ? 8_000_000L : hurry ? 4_000_000L : closely != null ? 1_200_000L : 400_000L);
        if (focus.place(draw, System.nanoTime(), 2_000_000L)) listFresh = false;
        seen = LandPace.glide(fast ? 0 : seen, home.range(pace), interval);
        look(start, x, y, z, lookX, lookZ, usual, realBlocks, turned);
        home.speed(start, interval, x, z);
        home.watchChunks(start, interval, x, y, z, realBlocks);

        LandView.Choice c = choice;
        boolean another = c != shown;
        if (another) adopt(c, x, z);
        if (another || turned || closely == null) {
            if (focus.look(start, closely, visible, x, y, z) || closely == null && closeCount > 0) listFresh = false;
        }
        if (!complete && shown.wanted() > 0 && shown.missing().length == 0 && waiting.get() == 0) {
            complete = true;
            int all = makes.get() - makesBefore;
            Log.info(String.format(Locale.ROOT, "Distant land: complete, %d pieces after %.1f s; %d of them were made now, in %.1f s of all workers together, %d computed from the seed",
                    pieces.size(), (start - since) / 1e9, all, (makeTime.get() - timeBefore) / 1e9, home.computed() - computedBefore));
        }
        int range = home.range(pace);
        showing = visible.length > 0;
        up = above(y);
        end = reach((int) seen, y);
        if (!showing) {
            inViewCount = closeCount = 0;
            return null;
        }
        eyeChunkX = (int) Math.floor(x) >> 4;
        eyeChunkZ = (int) Math.floor(z) >> 4;
        // A pack that has the land in a depth of its own, or gets a picture of it, fades the real chunks from about two thirds of their distance on.
        LandBridge.Painter pack = ShaderBridge.packActive() ? LandBridge.painter() : null;
        mask.eye(eyeChunkX, eyeChunkZ, pack != null && !pack.joined() ? Math.min(LandMask.REACH - 1, realBlocks * 6 / 160) : Integer.MAX_VALUE);
        cover(eyeChunkX, eyeChunkZ);
        boolean other = !listFresh || window != listWindow || x != listX || y != listY || z != listZ || !view.equals(listFor);
        if (other) fill(x, y, z, view, window);
        focus.drawn(close, closeCount, other);
        spent = System.nanoTime() - start;
        return list.size + closeCount == 0 || painter != null ? null : new LandFrame(draw, list, mask, range, home.sky, pace.twice(),
                closely != null || LandWish.pictures(Config.landDetail, Machine.gpuKind != HardwareDefaults.GpuKind.DISCRETE, pace.pixels()), close, closeCount);
    }

    /** Finished pieces go to the graphics card, for a small part of the frame. */
    void place(long start, long most) {
        Made next;
        while (System.nanoTime() - start < most && (next = made.poll()) != null) {
            waiting.decrementAndGet();
            LandMesher.Mesh m = next.mesh;
            LandPiece p = pieces.computeIfAbsent(m.key(), LandPiece::new);
            p.used = frame; // it is in use: what makes room below must not take this one away
            if (painter != null) {
                hand(p, next, start);
                continue;
            }
            int need = Math.ceilDiv(m.count(), LandMesher.PAGE), page = -1;
            if (need > 0) {
                page = draw.pool().take(need);
                if (page < 0) {
                    forget(300);
                    page = draw.pool().take(need);
                }
                if (page < 0 && draw.grow(need)) {
                    page = draw.pool().take(need);
                }
                if (page < 0) {
                    // The land's memory is full: coarser land needs less.
                    claimed.remove(m.key());
                    if (fewer()) continue;
                    if (start - wentWrong > 2_000_000_000L) {
                        wentWrong = start;
                        pace.tooMuch();
                    }
                    continue;
                }
                draw.write(page, m.slots());
            }
            if (p.pages > 0) draw.pool().give(p.page, p.pages);
            p.place(m, page, need);
            p.used = frame;
            claimed.remove(m.key());
            arrived = true;
            listFresh = false;
        }
        if (frame % 1024 == 0 && painter != null) forget(6000);
        if (frame % 1024 == 0 && draw != null && draw.pool().free() * 4 < draw.pool().pages()) forget(3000);
    }

    /** A piece goes to the shader pack. */
    private void hand(LandPiece p, Made m, long start) {
        try {
            meshBytes -= p.bytes;
            p.place(m.mesh, m.corners, painter);
            meshBytes += p.bytes;
        } finally {
            m.corners.free();
        }
        p.used = frame;
        claimed.remove(p.key);
        arrived = true;
        listFresh = false;
        long most = Machine.gpuKind == HardwareDefaults.GpuKind.DISCRETE ? 384 * MB : 128 * MB;
        if (scope != null) most = Math.max(most, scopeRoom + most * 3 / 4);
        if (meshBytes <= most || start - wentWrong < 2_000_000_000L) return;
        wentWrong = start;
        forget(300);
        if (meshBytes > most && !fewer()) pace.tooMuch();
    }

    /** Pieces that no choice of the last so many frames has asked for leave the graphics card. They come back from memory or disk. */
    private void forget(int frames) {
        for (Iterator<LandPiece> it = pieces.values().iterator(); it.hasNext(); ) {
            LandPiece p = it.next();
            if (chosen - p.used < frames) continue;
            p.ready = false;
            it.remove();
            if (p.pages > 0) draw.pool().give(p.page, p.pages);
            p.page = -1;
            p.pages = 0;
            p.giveBack();
            meshBytes -= p.bytes;
            p.bytes = 0;
        }
    }

    /**
     * The land's memory is full while somebody looks closely: then there is less of that, and the usual land stays as it is.
     *
     * @return whether that was it
     */
    private boolean fewer() {
        LandScope s = scope;
        if (s == null) return false;
        if (System.nanoTime() - fewerAt > 500_000_000L) {
            fewerAt = System.nanoTime();
            scopeMost = Math.max(64, Math.min(scopeMost, s.most) * 3 / 4);
            scope = null; // the next frame makes another one
        }
        return true;
    }

    private long fewerAt;

    /** So many pieces more there may be for what is looked at closely. */
    private int most() {
        if (scopeMost == 0) scopeMost = (Machine.gpuKind == HardwareDefaults.GpuKind.DISCRETE ? 4096 : 1280) / (painter == null ? 1 : 2);
        return scopeMost;
    }

    /** Whether something else is looked at closely than in the last choice. */
    private boolean scope(long start, Matrix4fc view, double perBlock, double usual) {
        LandScope before = scope;
        if (perBlock <= usual * 1.001) {
            scope = null;
            return before != null;
        }
        LandScope s = new LandScope(view, perBlock, most());
        if (before != null && s.still(before)) return false;
        if (before == null) {
            scopeSince = start;
            scopeRoom = meshBytes;
        } else s.columns = Math.max(LandScope.SHARP, before.columns / 1.2);
        scope = s;
        return true;
    }

    /** Asks the workers for a new choice when the eye has moved, the land has changed or the pace is another one. */
    void look(long start, double x, double y, double z, double lookX, double lookZ, double perBlock, int realBlocks, boolean turned) {
        scopeTurned |= turned;
        double pixels = pace.pixels() / perBlock;
        boolean moved = scopeTurned || !(Math.abs(x - choiceX) < LandHorizon.ASIDE && Math.abs(z - choiceZ) < LandHorizon.ASIDE && Math.abs(y - choiceY) < LandHorizon.UP) || Math.abs(pixels / choicePixels - 1) > .1 || chosenRange() != choiceRange;
        if (!moved && !arrived && shown.missing().length == 0 && (server == null || !server.due(start)) || start - lastChoice < (moved || scope != null ? 50_000_000L : 150_000_000L) || choosing.get()) return;
        lastChoice = start;
        choiceX = x;
        choiceZ = z;
        choiceY = y;
        choicePixels = pixels;
        choiceRange = chosenRange();
        arrived = scopeTurned = false;
        boolean weak = Machine.gpuKind != HardwareDefaults.GpuKind.DISCRETE;
        // From higher up than the game draws its chunks the land has all of the ground, else pieces beside real chunks must be such that can be cut.
        int near = y - 320 > LandDown.MOST * 16 ? -1 : realBlocks + 80;
        eye = new LandView.Eye(x, y, z, lookX, lookZ, 1 / pixels, reach(choiceRange, y), near, weak ? 1 : 0, scope);
        lookAgain.set(true);
    }

    private void adopt(LandView.Choice c, double x, double z) {
        shown = c;
        List<LandPiece> out = new ArrayList<>(c.draw().length);
        for (long key : c.draw()) {
            LandPiece p = pieces.get(key);
            if (p == null) continue;
            if (p.count == 0) continue;
            // The eye moves up to eight blocks before the next choice.
            p.directions = LandWindow.over(p.x - x - 16, p.z - z - 16, p.x + p.width - x + 16, p.z + p.width - z + 16);
            out.add(p);
        }
        visible = out.toArray(new LandPiece[0]);
        coveredFor = -1;
        listFresh = false;
    }

    private void cover(int cx, int cz) {
        if (coveredFor == mask.version()) return;
        coveredFor = mask.version();
        for (LandPiece p : visible) {
            boolean c = mask.covers(p.key, cx, cz), beside = !c && mask.touches(p.key, cx, cz, LandMask.REACH);
            if (c != p.covered || beside != p.beside) {
                p.covered = c;
                p.beside = beside;
                listFresh = false;
            }
        }
    }

    private void fill(double x, double y, double z, Matrix4fc view, long window) {
        list.clear();
        inViewCount = closeCount = 0;
        boolean closely = scope != null;
        if (inView.length < visible.length) inView = new LandPiece[visible.length];
        FrustumIntersection seen = new FrustumIntersection(view, false);
        for (LandPiece p : visible) {
            if (p.covered || !p.ready || (p.directions & window) == 0) continue;
            float x0 = (float) (p.x - x), z0 = (float) (p.z - z), w = (float) p.width;
            if (!seen.testAab(x0, (float) (p.low - 70 - 2 * (1 << p.level) - y), z0, x0 + w, (float) (p.high - y), z0 + w)) continue;
            LandFocus.Near n = closely && p.level == 0 && !p.beside ? focus.of(p.key) : null;
            if (n != null) {
                if (closeCount == close.length) close = java.util.Arrays.copyOf(close, Math.max(64, closeCount * 2));
                close[closeCount++] = n;
            } else if (painter != null) inView[inViewCount++] = p;
            else p.draw(list, x, y, z);
        }
        listFor.set(view);
        listX = x;
        listY = y;
        listZ = z;
        listWindow = window;
        listFresh = true;
    }

    // ---- the workers

    boolean choose() {
        if (!lookAgain.getAndSet(false)) return false;
        choosing.set(true);
        try {
            long at = frame;
            LandView.Choice c = LandView.choose(eye, new LandView.Pieces() {
                @Override
                public boolean ready(long key) {
                    LandPiece p = pieces.get(key);
                    if (p != null) p.used = at; // also those that are not drawn now: coarser ones, and what a hill hides
                    return p != null && p.ready;
                }

                @Override
                public double low(long key) {
                    LandPiece p = pieces.get(key);
                    return p == null ? LandView.Pieces.super.low(key) : p.low - 70 - 2 * (1 << p.level);
                }

                @Override
                public double high(long key) {
                    LandPiece p = pieces.get(key);
                    return p == null ? LandView.Pieces.super.high(key) : p.high;
                }

                @Override
                public boolean hidden(long key) {
                    LandPiece p = pieces.get(key);
                    return p == null || p.hidden || p.count == 0;
                }
            });
            chosen = at;
            if (server != null) server.want(c, store);
            LandView.Choice seen = hide(c, eye);
            next.set(0);
            choice = seen;
        } finally {
            choosing.set(false);
        }
        return true;
    }

    /** Leaves out what lies behind other land, and says where pieces of different levels meet. */
    private LandView.Choice hide(LandView.Choice c, LandView.Eye e) {
        Set<Long> all = new java.util.HashSet<>(c.draw().length * 2);
        for (long key : c.draw()) all.add(key);
        LandHorizon horizon = new LandHorizon(e.x(), e.y(), e.z());
        long[] out = new long[c.draw().length];
        int n = 0;
        for (long key : c.draw()) {
            LandPiece p = pieces.get(key);
            if (p == null || p.count == 0) continue;
            int level = LandKey.level(key), x = LandKey.x(key), z = LandKey.z(key);
            p.skirts = (all.contains(LandKey.of(level, x, z - 1)) ? 0 : 2) | (all.contains(LandKey.of(level, x, z + 1)) ? 0 : 4)
                    | (all.contains(LandKey.of(level, x - 1, z)) ? 0 : 8) | (all.contains(LandKey.of(level, x + 1, z)) ? 0 : 16);
            p.hidden = !horizon.sees(p.x, p.z, p.width, p.wall, p.high);
            if (!p.hidden) out[n++] = key;
        }
        return new LandView.Choice(java.util.Arrays.copyOf(out, n), c.missing(), c.wanted());
    }

    /** The view distance the server is asked for. {@code own}: the player's setting. */
    public static int near(int own) {
        LandHome h = home();
        return h == null || h.near == null || !Config.landNear.equals("auto") ? own : h.near.chunks(own, h.server.least());
    }

    boolean piece(LandMesher mesher) {
        if (gone || waiting.get() >= (hurry ? IN_A_HURRY : UPLOADS_WAITING)) return false;
        // What is missing comes first, then what has changed.
        LandView.Choice c = choice;
        for (int i; (i = next.getAndIncrement()) < c.missing().length; ) {
            long key = c.missing()[i];
            LandPiece p = pieces.get(key);
            if (p != null && p.ready) continue;
            // The server is still to say what is there. Until then coarser land stands in for it.
            if (server != null && !server.enough(key, store) || !claimed.add(key)) continue;
            make(mesher, key);
            return true;
        }
        for (Iterator<Long> it = redo.iterator(); it.hasNext(); ) {
            long key = it.next();
            if (!claimed.add(key)) continue;
            it.remove();
            if (pieces.containsKey(key)) {
                make(mesher, key);
                return true;
            }
            claimed.remove(key);
        }
        return false;
    }

    private void make(LandMesher mesher, long key) {
        boolean done = false;
        long start = System.nanoTime();
        try {
            long[] columns = store.withRim(key, home.maker);
            columnTime.addAndGet(System.nanoTime() - start);
            LandMesher.Mesh m = mesher.mesh(key, columns);
            Made ready = new Made(m, painter == null ? null : LandVertices.make(m, painter.skyLow(), home.sky, home.blocks, painter.pictures()));
            waiting.incrementAndGet();
            made.add(ready);
            if (gone) drop(made); // given back while this was being made
            done = true;
            makeTime.addAndGet(System.nanoTime() - start);
            makes.incrementAndGet();
        } finally {
            if (!done) claimed.remove(key);
        }
    }
}
