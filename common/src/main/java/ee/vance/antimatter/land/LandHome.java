package ee.vance.antimatter.land;

import ee.vance.antimatter.api.LandBridge;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.early.HardwareDefaults;
import ee.vance.antimatter.machine.Machine;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.chunk.LevelChunk;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * What is known about the land of one world, and the threads that find it out: its columns, the looks of its biomes, which chunks the
 * game draws, how fine this computer can have it. None of that depends on who draws, so it stays when a shader pack is switched
 * on or off. What does depend on it, the pieces on the graphics card, is a {@link Land}. There can be two: the one that is drawn, and
 * the one from before the last switch, which waits a while for the next.
 */
final class LandHome {
    private static final long MB = 1L << 20, DISK = 1024 * MB;
    /** So much of the graphics card's memory, and so long, for pieces that wait for the pack to be switched back. */
    private static final long WAITING = 256 * MB, WAITS = 300_000_000_000L;

    final ClientLevel level;
    final LandWorld world;
    final LandStore store;
    private final Path folder;
    final LandStore.Maker maker;
    final int sky;
    final int[] blocks;
    /** The land of both ways of drawing fits on the graphics card beside a shader pack. */
    private final boolean two;
    private final LandLook looks;
    /** The colours of the blocks were compared with those of the table. */
    private volatile boolean checked;
    /** Learned separately: a pack makes every pixel of land dearer. */
    private final LandPace own, pack;
    final LandMask mask = new LandMask();
    /** How many real chunks to ask the server for, or null: as many as the player has set. */
    final LandNear near;
    /** The server's own land, or null. */
    final LandServer.Source server;
    private Object models;

    private volatile Land land, aside;
    private long asideSince;

    // ---- shared with the workers
    private final ArrayDeque<LevelChunk> unread = new ArrayDeque<>();
    private final Set<LevelChunk> unreadSet = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    private final AtomicBoolean tidying = new AtomicBoolean();
    private volatile boolean closed;
    private volatile long lastTidy = System.nanoTime(), lastSave = lastTidy;
    private final long opened = lastTidy;
    private volatile boolean sure;
    private int compared, same;
    private final List<LevelChunk> undecided = new ArrayList<>();

    // ---- the thread that ticks
    /** Chunks to read, and the tick at which. */
    private final Map<Long, Integer> due = new HashMap<>();
    int ticks;

    LandHome(ClientLevel level, LandWorld world, LandBridge.Painter painter) {
        this.level = level;
        this.world = world;
        models = world.models();
        sky = world.sky();
        blocks = LandWorld.BLOCKS;
        looks = new LandLook(world.shared().resolve("biomes.txt"), LandWorld.ownTextures());
        boolean integrated = Machine.gpuKind != HardwareDefaults.GpuKind.DISCRETE;
        two = !integrated && (Machine.vramKb <= 0 || Machine.vramKb >= 5L << 20);
        own = LandPace.forCard(integrated, Machine.vramKb, Machine.THREADS, Machine.MAX_HEAP);
        pack = LandPace.forPack(integrated, Machine.THREADS, Machine.MAX_HEAP);
        LandWish.tell(own);
        LandWish.tell(pack);
        // Eight kilobytes a piece: between 8 and 48 MB, a hundredth of the game's memory.
        server = world.seeded() ? null : LandServer.source(world.dimension(), world.shared());
        folder = server == null ? world.folder() : LandServer.folder(server, world.shared());
        near = server == null ? null : new LandNear(LandNear.read(world.shared()));
        store = new LandStore(new LandFiles(folder, world.seeded()), (int) Math.clamp(Machine.MAX_HEAP / 100 / 8192, 1024, 6144));
        maker = world.seeded() ? new Careful(new LandSeed(world::ground, looks)) : LandStore.NONE;
        sure = server != null || !world.unsure();
        land = new Land(this, painter, pace(painter), null);
        int threads = pace(painter).workersWhileLoading();
        for (int i = 0; i < threads; i++) {
            int index = i;
            Thread t = new Thread(() -> work(index), "Antimatter land " + (i + 1));
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            t.start();
        }
        world.loaded(this::read);
        Log.info("Distant land: on" + (world.seeded() ? ", computed from the world's seed" : server != null ? ", sent by the server" : ", only what was seen before") + ", up to " + threads + " threads");
    }

    /** For tests: without a world and without threads. */
    LandHome(LandStore store, LandStore.Maker maker, LandBridge.Painter painter, boolean two) {
        this.store = store;
        this.maker = maker;
        this.two = two;
        level = null;
        world = null;
        folder = null;
        looks = null;
        near = null;
        server = null;
        sky = 15;
        blocks = new int[16];
        own = LandPace.forCard(false, 0, 8, 4L << 30);
        pack = LandPace.forPack(false, 8, 4L << 30);
        land = new Land(this, painter, pace(painter), null);
    }

    private LandPace pace(LandBridge.Painter painter) {
        return painter == null ? own : pack;
    }

    /** How the land is drawn at the moment. */
    Land land() {
        return land;
    }

    /** Pieces computed from the seed so far. */
    int computed() {
        return maker instanceof Careful c ? c.computed.get() : 0;
    }

    /**
     * Somebody else draws the land from now on: a shader pack, or the game again (null). Nothing that is known is lost, and the pieces of
     * the last time are used again if they are still there.
     */
    Land show(LandBridge.Painter painter) {
        Land before = land, waiting = aside, next;
        if (waiting != null && waiting.painter == painter) {
            next = waiting;
            next.again();
        } else {
            if (waiting != null) waiting.giveBack();
            next = new Land(this, painter, pace(painter), before);
        }
        boolean keep = two && before.bytes() <= WAITING;
        aside = keep ? before : null;
        asideSince = System.nanoTime();
        land = next;
        if (!keep) before.giveBack();
        Log.info("Distant land: drawn " + (painter == null ? "by the game" : "by the shader pack") + " now, " + (next == waiting ? next.count() + " pieces are still there" : "its pieces are made from what is known"));
        return next;
    }

    /** Once a tick. */
    void tick() {
        LandWish.tell(own);
        LandWish.tell(pack);
        forget(System.nanoTime());
        readDue();
        Object models = world.models();
        if (models != this.models) {
            // Other resource packs: blocks have other colours, and what is near is read again.
            this.models = models;
            world.forgetColours();
            world.loaded(this::read);
        }
        world.learnColours(24);
    }

    /** Nobody has switched back for a while. */
    void forget(long now) {
        Land waiting = aside;
        if (waiting == null || now - asideSince <= WAITS) return;
        aside = null;
        waiting.giveBack();
    }

    // ---- what the game tells

    /** A chunk has arrived: it is read a second later, when its light is there too. */
    void arrived(int x, int z) {
        due.put(LandKey.of(0, x, z), ticks + 20);
    }

    /** A block of this chunk has changed. Somebody who builds changes many: the chunk is read when five seconds are over. */
    void touched(int x, int z) {
        due.putIfAbsent(LandKey.of(0, x, z), ticks + 100);
    }

    /** The game does not draw this chunk any more: at once the land takes its place. */
    void gone(LevelChunk chunk) {
        int x = world.chunkX(chunk), z = world.chunkZ(chunk);
        if (due.remove(LandKey.of(0, x, z)) != null) read(chunk);
        mask.set(x, z, false);
    }

    private void readDue() {
        ticks++;
        for (Iterator<Map.Entry<Long, Integer>> it = due.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<Long, Integer> e = it.next();
            if (e.getValue() > ticks) continue;
            LevelChunk chunk = world.chunk(LandKey.x(e.getKey()), LandKey.z(e.getKey()));
            if (chunk != null) read(chunk);
            it.remove();
        }
    }

    /** Where a world generator of a mod cannot be asked from here, the land is what was seen, and nothing else changes. */
    private static final class Careful implements LandStore.Maker {
        private final LandStore.Maker seed;
        private final AtomicInteger errors = new AtomicInteger();
        /** Pieces that were computed: the rest came from memory or disk. */
        final AtomicInteger computed = new AtomicInteger();

        Careful(LandStore.Maker seed) {
            this.seed = seed;
        }

        @Override
        public void fill(long key, long[] columns) {
            make(key, columns);
        }

        @Override
        public long[] hang(long key, long[] columns) {
            try {
                return errors.get() >= 8 ? columns : seed.hang(key, columns);
            } catch (RuntimeException | LinkageError e) {
                errors.incrementAndGet();
                return columns;
            }
        }

        @Override
        public long[] make(long key, long[] columns) {
            if (errors.get() >= 8) return columns;
            try {
                long[] made = seed.make(key, columns);
                computed.incrementAndGet();
                return made;
            } catch (Throwable t) {
                int n = errors.incrementAndGet();
                if (n == 1) Log.error("Distant land: this world's generator could not be asked for a piece", t);
                if (n == 8) Log.warn("Distant land: only what was seen before is shown in this world");
                return columns;
            }
        }
    }

    // ---- which chunks the game draws, on the render thread

    private int watchedX = Integer.MIN_VALUE, watchedZ, watchedY, watchedReach;

    /** Since when a chunk is drawn while the land still shows in its place, in milliseconds, 0: it is not drawn. */
    private final int[] since = new int[LandMask.SIDE * LandMask.SIDE];
    /** Every chunk is asked about once in this time, a few rows in every frame, and waits no longer than that until it is complete. */
    private static final double ROUND = 150e6;
    private static final int LONGEST = 1500, LONGEST_NEAR = 250;
    private double rowsDue;
    private int maskRow;

    /**
     * Where the game draws a chunk the land steps aside, and it is the other way round at once when the game stops. Coming, a chunk is
     * complete first: its surface is built before the ground under the water, and it is on the list of what is drawn a moment after that.
     * Until then the land shows. Some parts are never built because nobody can see them, so the waiting has an end, near the eye soon.
     * It is a time and not a number of frames: a slow computer must not look at the coarse land for longer than a fast one.
     */
    void watchChunks(long start, long interval, double x, double y, double z, int realBlocks) {
        int r = Math.min(realBlocks / 16 + 2, LandMask.REACH), side = 2 * r + 1, cx = (int) Math.floor(x) >> 4, cz = (int) Math.floor(z) >> 4, cy = (int) Math.floor(y) >> 4;
        world.eye(x, y, z);
        // Also when the render distance gets shorter: the game can drop the chunks outside without a word, and nobody would ask about them again.
        if (cx != watchedX || cz != watchedZ || cy != watchedY || r != watchedReach) {
            mask.keep(watchedX = cx, watchedZ = cz, watchedReach = r);
            watchedY = cy;
            // The game has just let go of the chunks behind.
            for (int dz = -r; dz <= r; dz++) for (int dx = -r; dx <= r; dx++) if (mask.get(cx + dx, cz + dz) && !world.drawn(cx + dx, cz + dz)) mask.set(cx + dx, cz + dz, false);
        }
        int now = (int) (start / 1_000_000) | 1;
        rowsDue = Math.min(side, rowsDue + side * (interval / ROUND));
        for (; rowsDue >= 1; rowsDue--) {
            int dz = maskRow++ % side - r;
            for (int dx = -r; dx <= r; dx++) {
                int at = (cz + dz & LandMask.SIDE - 1) * LandMask.SIDE + (cx + dx & LandMask.SIDE - 1);
                if (!world.drawn(cx + dx, cz + dz)) {
                    since[at] = 0;
                    mask.set(cx + dx, cz + dz, false);
                } else if (!mask.get(cx + dx, cz + dz)) {
                    // Found for the first time: it is on the list of what is drawn a moment later.
                    if (since[at] == 0) since[at] = now;
                    else if (now - since[at] >= (Math.max(Math.abs(dx), Math.abs(dz)) * 2 <= r ? LONGEST_NEAR : LONGEST) || world.whole(cx + dx, cz + dz)) mask.set(cx + dx, cz + dz, true);
                }
            }
        }
    }

    // ---- the workers

    private void read(LevelChunk chunk) {
        synchronized (unread) {
            if (unreadSet.add(chunk)) unread.add(chunk);
        }
    }

    private void work(int index) {
        LandMesher mesher = new LandMesher();
        LandReader reader = new LandReader();
        int errors = 0;
        while (!closed) {
            Land l = land;
            try {
                long start = System.nanoTime();
                boolean did = index == 0 && l.choose();
                if (index < l.workers) did |= read(reader) || arrive(l) || tidy(start) || l.piece(mesher) || paint(l, start);
                if (!did) Thread.sleep(index < Math.max(1, l.workers) ? 4 : 40);
                else if (l.pause > 0) Thread.sleep(Math.min(250, (System.nanoTime() - start) * l.pause / 1_000_000));
            } catch (InterruptedException e) {
                return;
            } catch (Throwable t) {
                // One bad piece (a world generator of a mod that cannot be asked from here) is not the end, many are.
                if (closed) return;
                if (++errors == 1) Log.error("Distant land: a piece could not be made", t);
                if (errors > 20) {
                    Minecraft.getInstance().execute(() -> {
                        if (Land.home() == this) Land.failed(t);
                    });
                    return;
                }
            }
        }
    }

    private boolean read(LandReader reader) {
        LevelChunk chunk;
        synchronized (unread) {
            chunk = unread.poll();
            if (chunk == null) return false;
            unreadSet.remove(chunk);
        }
        boolean whole;
        try {
            whole = reader.read(chunk, world);
        } catch (RuntimeException e) {
            whole = false; // the chunk changed under the reader's eyes
        }
        if (!whole) {
            if (world.keeps(chunk)) read(chunk);
            Thread.yield();
            return false;
        }
        if (!sure && !belongs(chunk, reader.columns)) return true;
        if (looks.learn(reader.columns, reader.biomes)) store.learned();
        store.seen(world.chunkX(chunk), world.chunkZ(chunk), reader.columns, this::changed);
        return true;
    }

    /**
     * On a server of 26.4.1: is this the world the land on disk belongs to? Until that is known nothing is written, the
     * chunks wait. Half of the columns that are there must be as high as they were.
     */
    private synchronized boolean belongs(LevelChunk chunk, long[] columns) {
        if (sure) return true;
        int[] c = store.compare(world.chunkX(chunk), world.chunkZ(chunk), columns);
        compared += c[0];
        same += c[1];
        undecided.add(chunk);
        if (compared < 1024 && System.nanoTime() - opened < 10_000_000_000L) return false;
        if (same * 2 < compared) {
            world.another();
            Minecraft.getInstance().execute(() -> {
                if (Land.home() == this) Land.stop();
            });
            closed = true;
            return false;
        }
        sure = true;
        undecided.forEach(this::read);
        undecided.clear();
        return false;
    }

    void changed(long key) {
        land.changed(key);
        Land other = aside;
        if (other != null) other.changed(key);
    }

    /** A server may show less than this computer could. */
    int range(LandPace p) {
        return server == null ? p.range() : Math.min(p.range(), server.range());
    }

    /** A piece of the server. */
    private boolean arrive(Land l) {
        if (server == null || !server.arrive(world, store, looks, this::changed)) return false;
        l.fromServer();
        return true;
    }

    /** The server has said that it has land since this was opened, or does not have it any more. */
    boolean elsewhere() {
        return !world.seeded() && (server == null ? LandServer.has(world.dimension()) : !server.current());
    }

    private boolean tidy(long start) {
        if (start - lastTidy < 2_000_000_000L || !tidying.compareAndSet(false, true)) return false;
        try {
            store.lift(this::changed);
            if (!checked) {
                boolean before = looks.own();
                checked = looks.check(world::colour);
                if (checked && looks.own() != before) store.learned();
            }
            if (start - lastSave > 20_000_000_000L) {
                store.save();
                looks.save();
                if (server != null) server.save();
                lastSave = System.nanoTime();
            }
        } finally {
            lastTidy = System.nanoTime();
            tidying.set(false);
        }
        return true;
    }

    private final java.util.concurrent.ConcurrentLinkedQueue<Long> toPaint = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private final Set<Long> repainted = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final AtomicBoolean painting = new AtomicBoolean();
    private volatile long paintNext, shownNext, fastUntil;
    private double speed, speedX, speedZ;
    /** Blocks in a second: faster than a player runs. */
    private static final double FAST = 9;

    void speed(long start, long interval, double x, double z) {
        if (interval > 0) speed += (Math.hypot(x - speedX, z - speedZ) * 1e9 / interval - speed) * Math.min(1, interval / 200e6);
        speedX = x;
        speedZ = z;
        if (speed > FAST) fastUntil = start + 1_500_000_000L;
    }

    /**
     * Land that was painted before anybody had seen its biome is painted again, a piece at a time and the nearest first, while nothing
     * else is waiting and the player is not flying past it. That takes a fifth of one of these threads at most. The new
     * pictures come together every few seconds, because pieces beside each other share their edges.
     */
    private boolean paint(Land l, long start) {
        if (maker == LandStore.NONE || start < paintNext || start < fastUntil || !painting.compareAndSet(false, true)) return false;
        try {
            if (!repainted.isEmpty() && start > shownNext) {
                repainted.forEach(this::changed);
                repainted.clear();
                shownNext = start + 3_000_000_000L;
            }
            Long key = toPaint.poll();
            if (key == null) {
                LandView.Eye e = l.eye();
                java.util.List<Long> all = store.guessed(l::has);
                if (e != null) all.sort(java.util.Comparator.comparingDouble(k -> LandKey.distance(k, e.x(), e.z())));
                toPaint.addAll(all);
                paintNext = start + 1_000_000_000L;
                return false;
            }
            if (!l.has(key)) return true;
            store.paint(key, maker, repainted::add);
            long end = System.nanoTime();
            paintNext = end + Math.max(20_000_000L, 4 * (end - start));
            return true;
        } finally {
            painting.set(false);
        }
    }

    // ---- the end

    void close() {
        closed = true;
        if (near != null) near.write(world.shared());
        Land other = aside;
        aside = null;
        land.giveBack();
        if (other != null) other.giveBack();
        // The last things seen are written by a thread that the game waits for when it ends.
        Thread last = new Thread(() -> {
            try {
                LandReader reader = new LandReader();
                for (int i = 0; i < 4096 && read(reader); i++) ;
                store.lift(key -> {
                });
                store.save();
                looks.save();
                if (server != null) server.save();
                LandFiles.trim(folder, DISK);
            } catch (Throwable t) {
                Log.warn("Distant land: the last chunks are not saved: " + t);
            } finally {
                if (saving == Thread.currentThread()) saving = null; // a thread that has ended still knows its work, and through it the whole world
            }
        }, "Antimatter land saves");
        savingSince = System.nanoTime();
        saving = last;
        last.start();
    }

    private static volatile Thread saving;
    private static volatile long savingSince;

    /** The land that was there before is still being written: whoever opened the same files now would find them unfinished. Ten seconds at most, a slow disk is no reason to go without. */
    static boolean saves() {
        return saving != null && System.nanoTime() - savingSince < 10_000_000_000L;
    }

    static {
        // Quitting ends all threads at once: the one that saves gets the time it needs, but never more than three seconds.
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            Thread t = saving;
            LandHome l = Land.home();
            try {
                if (l != null) l.store.save();
                if (t != null) t.join(3000);
            } catch (Throwable ignored) {
            }
        }, "Antimatter land waits"));
    }
}
