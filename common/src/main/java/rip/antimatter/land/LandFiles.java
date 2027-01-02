package rip.antimatter.land;

import rip.antimatter.core.Log;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The land of one dimension on disk, so no piece is computed twice. A file holds 16 by 16 pieces of one level. Files are
 * read whole and written whole, first beside the old one and then in its place, so a crash never leaves half a file.
 */
public final class LandFiles {
    private static final int MAGIC = 0x414D4C44, VERSION = 3, SIDE = 16, OPEN = 96, LARGEST = 64 * 1024;
    /**
     * Stands behind the pieces, where versions before 0.5.15 do not look, so they read the file as before. Then follow four numbers, a
     * bit for every piece whose guessed columns are marked. A file one of those versions has written has none of this. The number is
     * another one whenever land is painted differently than before: what older versions have computed is then painted again once. Last: trees
     * with a trunk and a crown (0x414D5033 up to 0.6.1), then the exact shape of steep land with what hangs in the air (0x414D5034 up to 0.6.3),
     * then the colors of the pictures and not those of maps (0x414D5035).
     */
    private static final int MARKS = 0x414D5036;
    /** Behind the marks: what lies below land that hangs in the air ({@link LandStack}), again a length and that many bytes for every piece. Versions before do not look there either. */
    private static final int FLOORS = 0x414D4C32;
    // Append a separate bitset so older saves retain all observed surfaces and overhangs.
    private static final int FEATURES = 0x414d4633, WORDS = SIDE * SIDE / 64;

    private static final class Copy {
        private final long name;
        private final byte[][] pieces;
        private final byte[][] below;
        private final long[] marked;

        private Copy(long name, byte[][] pieces, byte[][] below, long[] marked) {
            this.name = name;
            this.pieces = pieces;
            this.below = below;
            this.marked = marked;
        }

        public long name() { return name; }
        public byte[][] pieces() { return pieces; }
        public byte[][] below() { return below; }
        public long[] marked() { return marked; }

        @Override public boolean equals(Object value) {
            if (value == this) return true;
            if (!(value instanceof Copy)) return false;
            Copy that = (Copy) value;
            return this.name == that.name
                    && java.util.Objects.equals(this.pieces, that.pieces)
                    && java.util.Objects.equals(this.below, that.below)
                    && java.util.Objects.equals(this.marked, that.marked);
        }

        @Override public int hashCode() {
            return java.util.Objects.hash(this.name, this.pieces, this.below, this.marked);
        }

    }

    private static final class Old {
        private final Path file;
        private final long size;
        private final long time;

        private Old(Path file, long size, long time) {
            this.file = file;
            this.size = size;
            this.time = time;
        }

        public Path file() { return file; }
        public long size() { return size; }
        public long time() { return time; }

        @Override public boolean equals(Object value) {
            if (value == this) return true;
            if (!(value instanceof Old)) return false;
            Old that = (Old) value;
            return java.util.Objects.equals(this.file, that.file)
                    && this.size == that.size
                    && this.time == that.time;
        }

        @Override public int hashCode() {
            return java.util.Objects.hash(this.file, this.size, this.time);
        }

    }

    private static final class Region {
        final byte[][] pieces = new byte[SIDE * SIDE][], below = new byte[SIDE * SIDE][];
        final long[] marked = new long[WORDS * 2];
        boolean changed;
    }

    /** Null: nothing is kept (a replay has no world of its own). */
    private final Path folder;
    /** The least recently used one goes first. Only touched under this object's lock, which is never held while computing. */
    private final LinkedHashMap<Long, Region> open = new LinkedHashMap<>(64, .75f, true);
    private boolean broken;
    /** What was not seen can be computed again. */
    private final boolean seeded;
    private final int previewFormat;

    public LandFiles(Path folder) {
        this(folder, false);
    }

    public LandFiles(Path folder, boolean seeded) {
        this(folder, seeded, false);
    }

    LandFiles(Path folder, boolean seeded, boolean enclosed) {
        // Only old Nether estimates need a new ceiling. Keep every seen column.
        this.previewFormat = enclosed ? 0x414d4634 : FEATURES;
        this.folder = folder;
        this.seeded = seeded;
    }

    public long[] read(long key) {
        byte[] packed, below;
        boolean own, preview;
        synchronized (this) {
            Region r = region(key);
            packed = r.pieces[index(key)];
            below = r.below[index(key)];
            own = (r.marked[index(key) >> 6] >>> index(key) & 1) != 0;
            preview = (r.marked[WORDS + (index(key) >> 6)] >>> index(key) & 1) != 0;
        }
        if (packed == null) return null;
        try {
            long[] c = LandCode.unpack(packed);
            // All that older versions have computed counts as guessed. So does what they have seen: nobody knows whether there is air below it.
            for (int i = 0; !own && i < c.length; i++) {
                if (seeded && c[i] != 0) c[i] = LandColumn.markGuessed(c[i]);
                c[i] = LandColumn.uncover(c[i]);
            }
            if (own && below != null) c = LandCode.floors(c, below);
            if (seeded && !preview) {
                for (int i = 0; i < LandKey.COLUMNS; i++)
                    if (!LandColumn.seen(c[i])) LandStack.put(c, LandKey.COLUMNS, i, 0L);
                c = LandStack.trim(c, LandKey.COLUMNS);
            }
            return c;
        } catch (IOException e) {
            synchronized (this) {
                region(key).pieces[index(key)] = null;
            }
            return null;
        }
    }

    public void write(long key, long[] columns) {
        byte[] packed = LandCode.pack(columns), below = LandCode.floors(columns);
        synchronized (this) {
            Region r = region(key);
            r.pieces[index(key)] = packed;
            r.below[index(key)] = below;
            r.marked[index(key) >> 6] |= 1L << index(key);
            r.marked[WORDS + (index(key) >> 6)] |= 1L << index(key);
            r.changed = true;
        }
    }

    /** Writes what has changed. Called by a worker now and then, and at the end. */
    public void save() {
        List<Copy> todo = new ArrayList<>();
        synchronized (this) {
            for (Map.Entry<Long, Region> e : open.entrySet()) {
                if (!e.getValue().changed) continue;
                e.getValue().changed = false;
                todo.add(new Copy(e.getKey(), e.getValue().pieces.clone(), e.getValue().below.clone(), e.getValue().marked.clone()));
            }
        }
        for (Copy c : todo) store(c.name, c.pieces, c.below, c.marked);
    }

    /** Keeps the folder below a size: files nobody has changed for the longest time go first, their land is made anew when needed. */
    public static void trim(Path folder, long most) {
        if (folder == null || !Files.isDirectory(folder)) return;
        List<Old> files = new ArrayList<>();
        long sum = 0;
        try (java.util.stream.Stream<Path> all = Files.walk(folder)) {
            for (Path p : (Iterable<Path>) all::iterator) {
                if (!p.getFileName().toString().endsWith(".land") || !Files.isRegularFile(p)) continue;
                files.add(new Old(p, Files.size(p), Files.getLastModifiedTime(p).toMillis()));
                sum += files.get(files.size() - 1).size;
            }
            if (sum <= most) return;
            files.sort(java.util.Comparator.comparingLong(Old::time));
            for (Old f : files) {
                if (sum <= most * 3 / 4) break;
                Files.deleteIfExists(f.file);
                sum -= f.size;
            }
        } catch (IOException | java.io.UncheckedIOException e) {
            Log.warn("Distant land: the folder cannot be tidied: " + e);
        }
    }

    private Region region(long key) {
        long name = LandKey.of(LandKey.level(key), LandKey.x(key) >> 4, LandKey.z(key) >> 4);
        Region r = open.get(name);
        if (r != null) return r;
        r = load(name);
        open.put(name, r);
        for (Iterator<Map.Entry<Long, Region>> it = open.entrySet().iterator(); open.size() > OPEN && it.hasNext(); ) {
            if (!it.next().getValue().changed) it.remove(); // a changed one stays until it is saved
        }
        return r;
    }

    private static int index(long key) {
        return (LandKey.z(key) & SIDE - 1) * SIDE + (LandKey.x(key) & SIDE - 1);
    }

    private Path file(long name) {
        return folder.resolve(LandKey.level(name) + "").resolve(LandKey.x(name) + "." + LandKey.z(name) + ".land");
    }

    private Region load(long name) {
        Region r = new Region();
        if (folder == null) return r;
        Path file = file(name);
        if (!Files.isRegularFile(file)) return r;
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(file), 1 << 16))) {
            if (in.readInt() != MAGIC || in.readInt() != VERSION) return r;
            for (int i = 0; i < r.pieces.length; i++) {
                int length = in.readInt();
                if (length < 0 || length > LARGEST) throw new IOException("length " + length);
                if (length > 0) in.readFully(r.pieces[i] = new byte[length]);
            }
            if (marks(in, r.marked)) {
                below(in, r.below);
                try {
                    if (in.readInt() == previewFormat)
                        for (int i = 0; i < WORDS; i++) r.marked[WORDS + i] = in.readLong();
                } catch (IOException old) {
                    // Recompute only the predictions made without surface features.
                }
            }
        } catch (IOException e) {
            Log.warn("Distant land: " + file.getFileName() + " cannot be read and is made anew (" + e + ")");
            return new Region();
        }
        return r;
    }

    /** Nothing behind the pieces, or something that ends too early: an older version has written this, and no piece is marked. */
    private static boolean marks(DataInputStream in, long[] marked) {
        long[] m = new long[WORDS];
        try {
            if (in.readInt() != MARKS) return false;
            for (int i = 0; i < m.length; i++) m[i] = in.readLong();
            System.arraycopy(m, 0, marked, 0, m.length);
            return true;
        } catch (IOException e) {
            return false; // as above
        }
    }

    /** What cannot be read is missing: the ground below that piece's islands then looks as it does beside them. */
    private static void below(DataInputStream in, byte[][] below) {
        try {
            if (in.readInt() != FLOORS) return;
            for (int i = 0; i < below.length; i++) {
                int length = in.readInt();
                if (length < 0 || length > LARGEST * LandStack.MOST) return;
                if (length > 0) {
                    byte[] b = new byte[length];
                    in.readFully(b);
                    below[i] = b;
                }
            }
        } catch (IOException e) {
            // the rest is missing
        }
    }

    private void store(long name, byte[][] pieces, byte[][] below, long[] marked) {
        if (broken || folder == null) return;
        Path file = file(name), beside = file.resolveSibling(file.getFileName() + ".new");
        try {
            Files.createDirectories(file.getParent());
            try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(beside), 1 << 16))) {
                out.writeInt(MAGIC);
                out.writeInt(VERSION);
                for (byte[] p : pieces) {
                    out.writeInt(p == null ? 0 : p.length);
                    if (p != null) out.write(p);
                }
                out.writeInt(MARKS);
                for (int i = 0; i < WORDS; i++) out.writeLong(marked[i]);
                out.writeInt(FLOORS);
                for (byte[] b : below) {
                    out.writeInt(b == null ? 0 : b.length);
                    if (b != null) out.write(b);
                }
                out.writeInt(previewFormat);
                for (int i = 0; i < WORDS; i++) out.writeLong(marked[WORDS + i]);
            }
            try {
                Files.move(beside, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(beside, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            // A full disk must not cost more than the land: nothing is written any more in this session.
            broken = true;
            try {
                Files.deleteIfExists(beside);
            } catch (IOException ignored) {
            }
            Log.warn("Distant land is not saved in this session: " + e);
        }
    }
}
