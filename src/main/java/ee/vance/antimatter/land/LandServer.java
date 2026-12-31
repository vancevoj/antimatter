package ee.vance.antimatter.land;

import ee.vance.antimatter.core.Log;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.function.LongConsumer;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;

/**
 * Land from a server that runs Antimatter Server. The server says how high its land is, which blocks lie on top and which biome that is;
 * the colours are this game's own, as for chunks it has seen itself. Of land nobody has visited it sends a coarse grid of heights and
 * biomes, and it is painted like the land of a world of one's own.
 */
public final class LandServer {
    public static final String CHANNEL = "antimatter:land";
    private static final int VERSION = 2, HELLO = 1, NAMES = 2, PIECES = 3, NEAR = 4, WANT = 2, STOP = 3, COLUMNS = 1, GRID = 2, SAME = 4;
    private static final int N = LandKey.SIZE, MOST_WANTED = 1024, LARGEST = 1 << 18;
    private static final long SILENCE = 20_000_000_000L, AGAIN = 4_000_000_000L;

    private record Dimension(int number, String name, int sea) {
    }

    /** A piece as it came. */
    private record Arrived(int dimension, long key, int stamp, boolean same, byte[] columns, byte[] grid) {
    }

    // ---- one connection. The network's thread writes, the game's thread and the land's workers read.
    private static volatile boolean offered;
    private static volatile LandServer session;
    private static Object connection;
    private static boolean said;
    private static volatile long asked;
    /** When something came last. */
    private static volatile long heard;

    private final long id;
    private final int range;
    private final List<Dimension> dimensions;
    private final List<String> names = new ArrayList<>();
    /** So many real chunks this client has to have at least, or it would lose sight of another player. 0: the server has not said so. */
    private volatile int least;
    /** What finds no place here is asked for again. */
    private final Queue<Arrived> arrived = new LinkedBlockingQueue<>(16384);

    private LandServer(long id, int range, List<Dimension> dimensions) {
        this.id = id;
        this.range = range;
        this.dimensions = dimensions;
    }

    /** The server has told which channels it listens on. The network's thread. */
    public static void offered(byte[] channels) {
        String all = new String(channels, StandardCharsets.UTF_8);
        if (all.contains(CHANNEL)) offered = true;
    }

    /** The network's thread. Whatever a server sends, this never throws. */
    public static void received(byte[] payload) {
        heard = System.nanoTime();
        try {
            read(ByteBuffer.wrap(payload));
        } catch (RuntimeException e) {
            Log.warn("Distant land: a packet of the server cannot be read (" + e + ")");
        }
    }

    /** Once a tick. {@code now}: the connection, or null. */
    static void tick(Object now, boolean wanted) {
        if (now != connection) {
            connection = now;
            said = false;
            session = null;
            if (now == null) offered = false;
        }
        if (now == null || !offered) return;
        if (wanted && !said) hello();
        if (!wanted && said) {
            said = false;
            session = null;
            LandWorld.send(new byte[]{STOP});
        }
    }

    private static void hello() {
        said = true;
        greet();
    }

    private static void greet() {
        asked = System.nanoTime();
        LandWorld.send(new byte[]{HELLO, VERSION});
    }

    /** The server has land and was asked for it, but has not answered yet. */
    static boolean pending() {
        return said && session == null && System.nanoTime() - asked < 3_000_000_000L;
    }

    private static void read(ByteBuffer b) {
        LandServer s = session;
        switch (b.get()) {
            case HELLO -> {
                if (b.get() != VERSION) return;
                long id = b.getLong();
                int range = varint(b);
                List<Dimension> all = new ArrayList<>();
                for (int n = varint(b), i = 0; i < n && i < 256; i++) {
                    String name = text(b);
                    signed(b);
                    all.add(new Dimension(i, name, signed(b)));
                }
                // The server has started its part again, but the world is the same: everything here stays.
                if (s != null && s.id == id && s.range == range && s.dimensions.equals(all)) return;
                session = new LandServer(id, range, List.copyOf(all));
                Log.info("Distant land: this server has land for " + all.size() + " dimensions");
            }
            case NAMES -> {
                if (s == null) return;
                int first = varint(b), n = varint(b);
                synchronized (s.names) {
                    if (first > s.names.size()) return;
                    for (int i = first; i < first + n; i++) {
                        if (i < s.names.size()) s.names.set(i, text(b));
                        else s.names.add(text(b));
                    }
                }
            }
            case PIECES -> {
                while (s != null && b.hasRemaining()) {
                    int dimension = varint(b), level = b.get(), x = signed(b), z = signed(b), stamp = b.getInt(), parts = b.get();
                    if (level < 0 || level > LandKey.TOP_LEVEL) return;
                    byte[] columns = (parts & COLUMNS) != 0 ? bytes(b) : null, grid = (parts & GRID) != 0 ? bytes(b) : null;
                    s.arrived.offer(new Arrived(dimension, LandKey.of(level, x, z), stamp, (parts & SAME) != 0, columns, grid));
                }
            }
            case NEAR -> {
                if (s != null) s.least = Math.clamp(varint(b), 0, 64);
            }
            default -> {
            }
        }
    }

    // ---- one world of it

    /** Where the land of one dimension comes from while somebody is in it. */
    static final class Source {
        private final LandServer from;
        private final Dimension dimension;
        private final Path file;
        /** What the server called the pieces that lie on disk. It says so when they are still right. */
        private final Map<Long, Integer> stamps = new ConcurrentHashMap<>();
        /** Answered since the land was opened. */
        private final Set<Long> answered = ConcurrentHashMap.newKeySet();
        /** The server knew nothing of these. That may change, so they are asked for again after a while. */
        private final Map<Long, Long> nothing = new ConcurrentHashMap<>();
        private volatile boolean changed;
        private volatile long lastAsked;
        /** Something that was asked for has not been answered, as far as is known. */
        private volatile boolean open;
        private int lastHash;

        private Source(LandServer from, Dimension dimension, Path folder) {
            this.from = from;
            this.dimension = dimension;
            file = folder.resolve("server.stamps");
            try {
                if (Files.isRegularFile(file)) {
                    ByteBuffer b = ByteBuffer.wrap(Files.readAllBytes(file));
                    while (b.remaining() >= 12) stamps.put(b.getLong(), b.getInt());
                }
            } catch (IOException e) {
                Log.warn("Distant land: what the server sent before is asked for again (" + e + ")");
            }
        }

        /** How far the server lets its land be seen, in blocks. */
        int range() {
            return from.range;
        }

        /** The fewest real chunks to ask for right now, 0: unknown. */
        int least() {
            return from.least;
        }

        boolean current() {
            return session == from;
        }

        /**
         * Whether a piece can be made already: the server has said what it knows of it, or all of it was seen anyway. Somebody who flies fast sees a few
         * chunks of a piece long before the answer comes. Made from those alone it would be a hole with an island in it, and take the place of
         * coarser land that is complete. Only when the server has said nothing at all for long, what there is has to do.
         */
        boolean enough(long key, LandStore store) {
            return answered.contains(key) || store.whole(key) || System.nanoTime() - heard > SILENCE && store.any(key);
        }

        /** Time to look whether the answers are there: a question can get lost, and somebody who stands still gives no other reason to ask again. */
        boolean due(long now) {
            return open && now - lastAsked > AGAIN;
        }

        /** Asks for whatever is in view and was not answered yet, the most urgent first. The list replaces the one before. */
        void want(LandView.Choice c, LandStore store) {
            long[] keys = new long[MOST_WANTED];
            int n = 0;
            for (long[] some : new long[][]{c.missing(), c.draw()}) {
                for (long key : some) {
                    if (n == MOST_WANTED) break;
                    Long when = nothing.get(key);
                    if (when != null ? System.nanoTime() - when > 60_000_000_000L : !answered.contains(key)) keys[n++] = key;
                }
            }
            open = n > 0;
            if (n == 0) return;
            int hash = Arrays.hashCode(Arrays.copyOf(keys, n));
            long now = System.nanoTime(), since = now - lastAsked;
            if (lastAsked != 0 && since < (hash == lastHash ? AGAIN : 250_000_000L)) return;
            lastAsked = now;
            lastHash = hash;
            // No answer for long: the server may have started its part again and not know this player any more.
            if (now - heard > SILENCE && now - asked > SILENCE) greet();
            ByteBuffer b = ByteBuffer.allocate(16 + n * 15);
            b.put((byte) WANT);
            putVarint(b, dimension.number);
            putVarint(b, n);
            for (int i = 0; i < n; i++) {
                long key = keys[i];
                Integer stamp = stamps.get(key);
                b.put((byte) LandKey.level(key));
                putSigned(b, LandKey.x(key));
                putSigned(b, LandKey.z(key));
                // Without the columns on disk the stamp is worth nothing.
                b.putInt(stamp != null && store.any(key) ? stamp : 0);
            }
            LandWorld.send(Arrays.copyOf(b.array(), b.position()));
        }

        /** Takes in one piece. False when there is none, or its blocks have no colours yet. */
        boolean arrive(LandWorld world, LandStore store, LandLook looks, LongConsumer changedPiece) {
            Arrived a = from.arrived.poll();
            if (a == null) return false;
            if (a.dimension != dimension.number) return true;
            if (!a.same) {
                Boolean done;
                try {
                    done = take(a, world, store, looks, changedPiece);
                } catch (DataFormatException | RuntimeException e) {
                    Log.warn("Distant land: a piece of the server cannot be read (" + e + ")");
                    done = true;
                }
                if (!done) {
                    from.arrived.offer(a);
                    return false;
                }
                stamps.put(a.key, a.stamp);
                changed = true;
            }
            if (a.same || a.columns != null || a.grid != null) nothing.remove(a.key);
            else nothing.put(a.key, System.nanoTime());
            answered.add(a.key);
            return true;
        }

        private boolean take(Arrived a, LandWorld world, LandStore store, LandLook looks, LongConsumer changedPiece) throws DataFormatException {
            long[] columns = new long[LandKey.COLUMNS];
            String[] biomes = new String[LandKey.COLUMNS];
            if (a.columns != null && !paint(a, world, columns, biomes)) return false;
            if (a.columns != null && LandKey.level(a.key) == 0) learn(looks, columns, biomes);
            store.take(a.key, columns, world::holds, whole -> {
                if (a.grid != null) {
                    try {
                        grid(a, world, looks, whole);
                    } catch (DataFormatException e) {
                        throw new IllegalArgumentException(e);
                    }
                }
            }, changedPiece);
            return true;
        }

        private static void learn(LandLook looks, long[] columns, String[] biomes) {
            for (String b : biomes) if (b == null) return;
            looks.learn(columns, biomes);
        }

        /** The columns of the server in this game's colours. False: a block has none yet. */
        private boolean paint(Arrived a, LandWorld world, long[] out, String[] biomes) throws DataFormatException {
            ByteBuffer b = inflate(a.columns);
            int flags = b.get(), level = LandKey.level(a.key), x0 = LandKey.x(a.key) * LandKey.width(level), z0 = LandKey.z(a.key) * LandKey.width(level);
            byte[] kinds = new byte[LandKey.COLUMNS];
            b.get(kinds);
            int[] tops = new int[kinds.length], grounds = new int[kinds.length];
            int row = 0, last = 0, n = 0;
            for (int i = 0; i < kinds.length; i++) {
                if (i % N == 0) last = row;
                if (there(kinds[i])) {
                    last += signed(b);
                    n++;
                }
                tops[i] = grounds[i] = last;
                if (i % N == 0) row = last;
            }
            for (int i = 0; i < kinds.length; i++) if (kinds[i] == LandColumn.WATER || kinds[i] == LandColumn.TREE) grounds[i] = tops[i] - signed(b);
            int[] blocks = palette(b, n), climates = palette(b, n);
            String[] names = from.known();
            LandWorld.Paint[] paints = new LandWorld.Paint[n];
            Map<Integer, LandWorld.Paint> found = new java.util.HashMap<>();
            boolean all = true;
            for (int i = 0; i < n; i++) {
                paints[i] = found.computeIfAbsent(blocks[i], k -> world.paint(names[k]));
                all &= paints[i] != null;
            }
            if (!all) return false;
            Map<Long, Integer> colours = new java.util.HashMap<>();
            for (int i = 0, k = 0; i < kinds.length; i++) {
                if (kinds[i] == LandColumn.VOID) out[i] = LandColumn.markSeen(LandColumn.nothing());
                if (!there(kinds[i])) continue;
                LandWorld.Paint p = paints[k];
                String name = names[climates[k]];
                Holder<Biome> biome = world.biome(name);
                int x = x0 + (i % N << level), z = z0 + (i / N << level), light = (flags & 1) != 0 ? b.get(b.position() + k) & 15 : 0;
                int rgb = biome == null ? p.rgb() : colours.computeIfAbsent((long) blocks[k] << 32 | climates[k], q -> p.colour(biome.value(), x, z));
                // The bottom of deep water was not looked for: it has no block.
                if (kinds[i] == LandColumn.WATER) out[i] = LandColumn.water(tops[i], grounds[i], biome == null ? 0x3F76E4 : biome.value().getWaterColor(), light, LandPaint.bed(names[blocks[k]].endsWith("air") ? 0x8C8260 : rgb));
                else out[i] = LandColumn.of(kinds[i], tops[i], grounds[i], rgb, light, kinds[i] == LandColumn.GROUND && p.grassy());
                // The server names the leaves, not the snow on them.
                if (kinds[i] == LandColumn.TREE && biome != null && world.climate(name, x, tops[i], z, dimension.sea).snow()) out[i] = LandColumn.markCapped(out[i]);
                out[i] = LandColumn.markSeen(out[i]);
                biomes[i] = name;
                k++;
            }
            return true;
        }

        /** Fills what is not known from the grid. */
        private void grid(Arrived a, LandWorld world, LandLook looks, long[] columns) throws DataFormatException {
            ByteBuffer b = inflate(a.grid);
            int level = LandKey.level(a.key), step = 1 << b.get(), n = b.get(), last = 0;
            if (n < 2 || (n - 1) * step != LandKey.width(level)) throw new IllegalArgumentException("a grid of " + n + " times " + step);
            int[] heights = new int[n * n];
            for (int i = 0; i < heights.length; i++) {
                last += signed(b);
                heights[i] = last <= -1024 ? LandGround.NONE : last * 2;
            }
            String[] names = from.known();
            int[] found = new int[b.get() & 255];
            for (int i = 0; i < found.length; i++) found[i] = varint(b);
            LandGround.Climate[] climates = new LandGround.Climate[heights.length];
            int x0 = LandKey.x(a.key) * LandKey.width(level), z0 = LandKey.z(a.key) * LandKey.width(level);
            for (int i = 0; i < climates.length; i++) {
                climates[i] = world.climate(names[found[b.get()]], x0 + i % n * step, Math.max(heights[i], dimension.sea), z0 + i / n * step, dimension.sea);
            }
            LandSeed.spread(level, x0, z0, step, n, heights, climates, dimension.sea, looks, columns);
        }

        void save() {
            if (!changed) return;
            changed = false;
            ByteBuffer b = ByteBuffer.allocate(stamps.size() * 12 + 1200);
            stamps.forEach((k, s) -> {
                if (b.remaining() >= 12) b.putLong(k).putInt(s);
            });
            try {
                Files.createDirectories(file.getParent());
                Path fresh = file.resolveSibling("server.stamps.new");
                Files.write(fresh, Arrays.copyOf(b.array(), b.position()));
                Files.move(fresh, file, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                Log.warn("Distant land: the server's stamps are not saved: " + e);
            }
        }
    }

    private String[] known() {
        synchronized (names) {
            return names.toArray(new String[0]);
        }
    }

    /** The server's land for a dimension, or null. {@code shared}: the folder of all land. */
    static Source source(String dimension, Path shared) {
        LandServer s = session;
        if (s == null) return null;
        for (Dimension d : s.dimensions) {
            if (!d.name.equals(dimension)) continue;
            // A land that is opened anew asks anew.
            s.arrived.clear();
            return new Source(s, d, folder(s, d, shared));
        }
        return null;
    }

    static Path folder(Source s, Path shared) {
        return folder(s.from, s.dimension, shared);
    }

    private static Path folder(LandServer s, Dimension d, Path shared) {
        return shared.resolve("server-" + Long.toHexString(s.id)).resolve(d.name.replace(':', '_').replace('/', '_'));
    }

    /** Whether a server's land is there for this dimension. */
    static boolean has(String dimension) {
        LandServer s = session;
        if (s != null) for (Dimension d : s.dimensions) if (d.name.equals(dimension)) return true;
        return false;
    }

    // ---- numbers and texts of the packets

    private static boolean there(int kind) {
        return kind == LandColumn.GROUND || kind == LandColumn.WATER || kind == LandColumn.TREE;
    }

    private static int[] palette(ByteBuffer b, int n) {
        int[] found = new int[varint(b)], out = new int[n];
        for (int i = 0; i < found.length; i++) found[i] = varint(b);
        for (int i = 0; i < n; i++) out[i] = found[found.length > 1 ? varint(b) : 0];
        return out;
    }

    private static ByteBuffer inflate(byte[] packed) throws DataFormatException {
        Inflater f = new Inflater(true);
        try {
            f.setInput(packed);
            byte[] out = new byte[16384];
            int n = 0;
            while (true) {
                int k = f.inflate(out, n, out.length - n);
                n += k;
                if (f.finished()) return ByteBuffer.wrap(out, 0, n);
                if (n == out.length) {
                    if (n >= LARGEST) throw new DataFormatException("too large");
                    out = Arrays.copyOf(out, n * 2);
                } else if (k == 0) throw new DataFormatException("cut off");
            }
        } finally {
            f.end();
        }
    }

    private static byte[] bytes(ByteBuffer b) {
        int n = varint(b);
        if (n < 0 || n > b.remaining()) throw new IllegalArgumentException("a length of " + n);
        byte[] out = new byte[n];
        b.get(out);
        return out;
    }

    private static String text(ByteBuffer b) {
        return new String(bytes(b), StandardCharsets.UTF_8);
    }

    static int varint(ByteBuffer b) {
        int v = 0;
        for (int shift = 0; shift < 35; shift += 7) {
            int c = b.get();
            v |= (c & 127) << shift;
            if (c >= 0) return v;
        }
        throw new IllegalArgumentException("a number without an end");
    }

    static int signed(ByteBuffer b) {
        int v = varint(b);
        return v >>> 1 ^ -(v & 1);
    }

    static void putVarint(ByteBuffer b, int v) {
        for (; (v & ~127) != 0; v >>>= 7) b.put((byte) (v | 128));
        b.put((byte) v);
    }

    static void putSigned(ByteBuffer b, int v) {
        putVarint(b, v << 1 ^ v >> 31);
    }
}
