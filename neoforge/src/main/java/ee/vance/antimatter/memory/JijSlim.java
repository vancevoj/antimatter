package ee.vance.antimatter.memory;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;

import java.io.IOException;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Jars nested in mod jars (jar-in-jar) are opened by FML through the JDK zip filesystem, which reads each nested jar
 * completely into a byte array on the Java heap, and FML opens every nested jar three times (JarJar's {@code jij:}
 * filesystem, the candidate and the final union filesystem): 222 MB on the 174-mod pack, all of it live.
 *
 * <p>This moves those bytes out of the heap: every nested jar is written once to {@code .antimatter/jij/<sha256>.jar}
 * and each of its zip filesystems reads from that file instead (same bytes, verified byte for byte before the swap and
 * by reading an entry before and after). The three copies of the central directory, identical by construction, become
 * one array. Nothing else in the filesystems changes. Off switch: {@code mem.jij}.
 */
public final class JijSlim {
    private static final String ZIPFS = "jdk.nio.zipfs.ZipFileSystem";
    private static final String ARRAY_CHANNEL = "jdk.nio.zipfs.ByteArrayChannel";
    private static final String UNION = "cpw.mods.niofs.union.UnionFileSystem";
    private static final String JARJAR_FS = "net.neoforged.jarjar.nio.pathfs.PathFileSystem";

    private static volatile String summary = "not run yet";
    private static long movedBytes, sharedCenBytes;
    private static int swapped;
    /** Backing files in use (kept so they stay open as long as the game runs). */
    private static final Map<String, FileSliceChannel.Backing> BACKINGS = new HashMap<>();

    private JijSlim() {
    }

    public static String line() {
        return "Nested jars: " + summary;
    }

    /** Finds every zip filesystem that holds a nested jar in a heap array and moves it to a file. Idempotent. */
    public static synchronized void run(Path gameDir, Iterable<Path> modRoots) {
        if (!Feature.MEM_JIJ.on()) {
            return;
        }
        long t0 = System.nanoTime();
        try {
            Set<FileSystem> seen = Collections.newSetFromMap(new IdentityHashMap<>());
            List<FileSystem> zips = new ArrayList<>();
            List<FileSystem> unions = new ArrayList<>();
            for (Path p : modRoots) {
                visit(p.getFileSystem(), seen, zips, unions);
            }
            // Every union filesystem FML made, also those of libraries and candidates not in the mod list.
            for (FileSystem u : new ArrayList<>(unions)) {
                Object provider = Internals.get(u, "provider");
                Object map = Internals.get(provider, "fileSystems");
                List<Object> all;
                synchronized (map) {
                    all = new ArrayList<>(((Map<?, ?>) map).values());
                }
                for (Object o : all) {
                    visit((FileSystem) o, seen, zips, unions);
                }
                break;
            }
            Path dir = gameDir.resolve(".antimatter").resolve("jij");
            int[] r = slim(zips, unions, dir, false);
            sharedCenBytes += shareDirectories(zips);
            if (r == null) {
                summary = String.format(Locale.ROOT, "%d filesystems moved, %d MB off the heap, %d MB of shared directories (%d zip filesystems checked)",
                        swapped, movedBytes >> 20, sharedCenBytes >> 20, zips.size());
                return;
            }
            int records = r[0], checkedEntries = r[1];
            cleanup(dir, BACKINGS.keySet());
            summary = String.format(Locale.ROOT, "%d filesystems moved, %d MB off the heap, %d MB of shared directories, %d records, %d entries verified (%.0f ms)",
                    swapped, movedBytes >> 20, sharedCenBytes >> 20, records, checkedEntries, (System.nanoTime() - t0) / 1e6);
            Log.info("Memory: " + line());
        } catch (Throwable t) {
            summary = "failed: " + t;
            Guard.fail(Feature.MEM_JIJ, t);
        }
    }

    /**
     * Moves every array-backed zip filesystem in {@code zips} to a file in {@code dir}; returns {records, verified
     * entries}, or null when there was nothing to move. Throws (after swapping back the one in progress) when a
     * filesystem reads differently afterwards.
     */
    static int[] slim(List<FileSystem> zips, List<FileSystem> unions, Path dir, boolean fullCheck) throws Throwable {
        // Group the array-backed ones by content.
        Map<String, List<FileSystem>> byContent = new LinkedHashMap<>();
        Map<String, byte[]> bufOf = new HashMap<>();
        Map<String, Integer> lenOf = new HashMap<>();
        for (FileSystem z : zips) {
            Object ch = Internals.get(z, "ch");
            if (ch == null || !ch.getClass().getName().equals(ARRAY_CHANNEL) || Internals.getBoolean(ch, "closed")) {
                continue;
            }
            byte[] buf = (byte[]) Internals.get(ch, "buf");
            int last = Internals.getInt(ch, "last");
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(buf, 0, last);
            String key = HexFormat.of().formatHex(md.digest()) + "-" + last;
            byContent.computeIfAbsent(key, k -> new ArrayList<>()).add(z);
            bufOf.putIfAbsent(key, buf);
            lenOf.putIfAbsent(key, last);
        }
        if (byContent.isEmpty()) {
            return null;
        }
        Files.createDirectories(dir);
        Map<FileSystem, SeekableByteChannel> replaced = new IdentityHashMap<>();
        int checkedEntries = 0;
        for (Map.Entry<String, List<FileSystem>> e : byContent.entrySet()) {
            String key = e.getKey();
            byte[] buf = bufOf.get(key);
            int len = lenOf.get(key);
            Path file = dir.resolve(key + ".jar");
            ensureFile(file, buf, len);
            FileSliceChannel.Backing backing;
            synchronized (BACKINGS) {
                backing = BACKINGS.get(key);
                if (backing == null || !backing.file.isOpen()) {
                    backing = new FileSliceChannel.Backing(file);
                    BACKINGS.put(key, backing);
                }
            }
            if (backing.size != len) {
                throw new IOException("size mismatch for " + file);
            }
            for (FileSystem z : e.getValue()) {
                Object old = Internals.get(z, "ch");
                if (old == null || !old.getClass().getName().equals(ARRAY_CHANNEL)) {
                    continue;
                }
                Map<String, byte[]> before = sample(z, fullCheck);
                FileSliceChannel fresh = new FileSliceChannel(backing);
                // zipfs reads under the channel's monitor and re-reads the field inside it, so holding the old
                // channel's monitor while swapping means no reader is mid-read on it afterwards.
                synchronized (old) {
                    if (Internals.get(z, "ch") != old) {
                        fresh.close();
                        continue;
                    }
                    Internals.put(z, "ch", fresh);
                }
                Map<String, byte[]> after;
                try {
                    after = sample(z, fullCheck);
                } catch (Throwable t) {
                    after = null;
                }
                if (after == null || !sameContent(before, after)) {
                    synchronized (fresh) {
                        Internals.put(z, "ch", old);
                    }
                    fresh.close();
                    throw new IllegalStateException("nested jar " + key + " reads differently from the file; swapped back");
                }
                checkedEntries += before.size();
                replaced.put(z, fresh);
                swapped++;
                movedBytes += len;
            }
        }
        // FML's union filesystems also keep the channel in a private record; give them the new channel so the old
        // array has no holder left.
        int records = 0;
        for (FileSystem u : unions) {
            records += replaceRecords(u, replaced);
        }
        return new int[]{records, checkedEntries};
    }

    /**
     * A jar opened by several zip filesystems (the loader opens mod jars and nested jars two or three times) has one
     * central directory array per filesystem, equal byte for byte. zipfs only reads it (entries are found by offset
     * into it), so one array serves them all, and their index nodes share name arrays. Returns the bytes freed.
     */
    static long shareDirectories(List<FileSystem> zips) throws NoSuchFieldException {
        Map<Long, List<byte[]>> canon = new HashMap<>();
        Map<byte[], List<FileSystem>> byCen = new IdentityHashMap<>();
        long freed = 0;
        for (FileSystem z : zips) {
            if (!z.getClass().getName().equals(ZIPFS) || !z.isOpen()) {
                continue;
            }
            byte[] cen = (byte[]) Internals.get(z, "cen");
            if (cen == null) {
                continue;
            }
            long key = ((long) cen.length << 32) ^ Arrays.hashCode(cen);
            List<byte[]> same = canon.computeIfAbsent(key, k -> new ArrayList<>(1));
            byte[] match = null;
            for (byte[] c : same) {
                if (c == cen || Arrays.equals(c, cen)) {
                    match = c;
                    break;
                }
            }
            if (match == null) {
                same.add(cen);
                match = cen;
            } else if (match != cen) {
                Internals.put(z, "cen", match);
                freed += cen.length;
            }
            byCen.computeIfAbsent(match, k -> new ArrayList<>()).add(z);
        }
        // Entry names: every index node holds its own copy of its name, equal across those filesystems. zipfs never
        // writes a stored node's name (only its per-thread lookup key, which is not in the index).
        for (List<FileSystem> group : byCen.values()) {
            if (group.size() < 2) {
                continue;
            }
            Map<ByteBuffer, byte[]> names = new HashMap<>();
            for (Object node : inodeKeys(group.get(0))) {
                byte[] nm = (byte[]) Internals.get(node, "name");
                names.putIfAbsent(ByteBuffer.wrap(nm), nm);
            }
            for (int i = 1; i < group.size(); i++) {
                for (Object node : inodeKeys(group.get(i))) {
                    byte[] nm = (byte[]) Internals.get(node, "name");
                    byte[] c = names.get(ByteBuffer.wrap(nm));
                    if (c != null && c != nm) {
                        Internals.put(node, "name", c);
                        freed += 16 + ((nm.length + 7) & ~7);
                    }
                }
            }
        }
        return freed;
    }

    private static List<Object> inodeKeys(FileSystem z) throws NoSuchFieldException {
        Object m = Internals.get(z, "inodes");
        if (!(m instanceof Map<?, ?> map)) {
            return List.of();
        }
        try {
            return new ArrayList<>(map.keySet());
        } catch (java.util.ConcurrentModificationException e) {
            return List.of();
        }
    }

    private static void visit(FileSystem fs, Set<FileSystem> seen, List<FileSystem> zips, List<FileSystem> unions) throws Throwable {
        if (fs == null || !seen.add(fs)) {
            return;
        }
        String cn = fs.getClass().getName();
        switch (cn) {
            case ZIPFS -> {
                zips.add(fs);
                Object outer = Internals.get(fs, "zfpath");
                if (outer instanceof Path p) {
                    visit(p.getFileSystem(), seen, zips, unions);
                }
            }
            case JARJAR_FS -> {
                Object lazy = Internals.get(fs, "innerSystem");
                if (lazy != null && Internals.get(lazy, "value") instanceof FileSystem inner) {
                    visit(inner, seen, zips, unions);
                }
                if (Internals.get(fs, "target") instanceof Path p) {
                    visit(p.getFileSystem(), seen, zips, unions);
                }
            }
            case UNION -> {
                unions.add(fs);
                if (Internals.get(fs, "basepaths") instanceof List<?> l) {
                    for (Object o : l) {
                        if (o instanceof Path p) {
                            visit(p.getFileSystem(), seen, zips, unions);
                        }
                    }
                }
                if (Internals.get(fs, "embeddedFileSystems") instanceof Map<?, ?> m) {
                    for (Object rec : new ArrayList<>(m.values())) {
                        if (rec != null) {
                            visit((FileSystem) recordGetter(rec.getClass(), "fs").invoke(rec), seen, zips, unions);
                        }
                    }
                }
            }
            default -> {
            }
        }
    }

    private static final Map<String, MethodHandle> HANDLES = new HashMap<>();

    private static MethodHandle recordGetter(Class<?> rc, String name) throws ReflectiveOperationException {
        String k = rc.getName() + "." + name;
        MethodHandle h = HANDLES.get(k);
        if (h == null) {
            h = Internals.TRUSTED.findGetter(rc, name, rc.getDeclaredField(name).getType());
            HANDLES.put(k, h);
        }
        return h;
    }

    @SuppressWarnings("unchecked")
    private static int replaceRecords(FileSystem union, Map<FileSystem, SeekableByteChannel> replaced) throws Throwable {
        if (!(Internals.get(union, "embeddedFileSystems") instanceof HashMap<?, ?> raw)) {
            return 0;
        }
        HashMap<Object, Object> m = (HashMap<Object, Object>) raw;
        int n = 0;
        for (Map.Entry<Object, Object> e : new ArrayList<>(m.entrySet())) {
            Object rec = e.getValue();
            if (rec == null) {
                continue;
            }
            Class<?> rc = rec.getClass();
            FileSystem fs = (FileSystem) recordGetter(rc, "fs").invoke(rec);
            SeekableByteChannel ch = replaced.get(fs);
            if (ch == null || recordGetter(rc, "fsCh").invoke(rec) == ch) {
                continue;
            }
            MethodHandle ctor = Internals.TRUSTED.findConstructor(rc, MethodType.methodType(void.class, Path.class, FileSystem.class, SeekableByteChannel.class));
            Object fresh = ctor.invoke((Path) recordGetter(rc, "path").invoke(rec), fs, ch);
            // Same key, value only: no structural change, concurrent readers see the old or the new record.
            if (m.replace(e.getKey(), rec, fresh)) {
                n++;
            }
        }
        return n;
    }

    /** Some entries of a zip filesystem, read through it. */
    private static Map<String, byte[]> sample(FileSystem z, boolean all) throws IOException {
        Map<String, byte[]> out = new LinkedHashMap<>();
        Path root = z.getPath("/");
        int limit = all ? Integer.MAX_VALUE : 2;
        try (Stream<Path> s = Files.walk(root)) {
            for (Path p : (Iterable<Path>) s::iterator) {
                if (out.size() >= limit) {
                    break;
                }
                if (Files.isRegularFile(p)) {
                    out.put(p.toString(), Files.readAllBytes(p));
                }
            }
        }
        return out;
    }

    private static boolean sameContent(Map<String, byte[]> a, Map<String, byte[]> b) {
        if (!a.keySet().equals(b.keySet())) {
            return false;
        }
        for (Map.Entry<String, byte[]> e : a.entrySet()) {
            if (!Arrays.equals(e.getValue(), b.get(e.getKey()))) {
                return false;
            }
        }
        return true;
    }

    private static void ensureFile(Path file, byte[] buf, int len) throws IOException {
        if (Files.isRegularFile(file) && Files.size(file) == len && fileEquals(file, buf, len)) {
            return;
        }
        Path tmp = file.resolveSibling(file.getFileName() + "." + ProcessHandle.current().pid() + ".tmp");
        try (FileChannel fc = FileChannel.open(tmp, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
            ByteBuffer b = ByteBuffer.wrap(buf, 0, len);
            while (b.hasRemaining()) {
                fc.write(b);
            }
            fc.force(false);
        }
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        if (!fileEquals(file, buf, len)) {
            throw new IOException("written file differs: " + file);
        }
    }

    private static boolean fileEquals(Path file, byte[] buf, int len) throws IOException {
        try (FileChannel fc = FileChannel.open(file, StandardOpenOption.READ)) {
            if (fc.size() != len) {
                return false;
            }
            ByteBuffer b = ByteBuffer.allocate(1 << 20);
            int off = 0;
            while (off < len) {
                b.clear();
                int n = fc.read(b, off);
                if (n <= 0) {
                    return false;
                }
                if (Arrays.mismatch(b.array(), 0, n, buf, off, off + n) >= 0) {
                    return false;
                }
                off += n;
            }
            return true;
        }
    }

    /** Files from other packs or older mod versions: removed when no backing of this session uses them. */
    private static void cleanup(Path dir, Set<String> keep) {
        Set<String> names = new HashSet<>();
        for (String k : keep) {
            names.add(k + ".jar");
        }
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
            for (Path p : ds) {
                String n = p.getFileName().toString();
                if (!names.contains(n) && (n.endsWith(".jar") || n.endsWith(".tmp"))) {
                    try {
                        Files.deleteIfExists(p);
                    } catch (IOException ignored) {
                        // in use by another running instance of the same game directory: keep
                    }
                }
            }
        } catch (IOException ignored) {
        }
    }
}
