package ee.vance.antimatter.memory;

import com.mojang.datafixers.DataFix;
import com.mojang.datafixers.DataFixer;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.ByteArrayTag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.StringTag;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import java.util.stream.Stream;
import java.util.zip.GZIPOutputStream;

/**
 * Upgraded structure files, kept on disk.
 *
 * <p>Mods ship structure files (.nbt) saved by older game versions. Every time the game loads one (world generation,
 * also again after ModernFix's soft cache let it go) DataFixerUpper upgrades it, and to do that it builds rewrite rules
 * for the file's data version: about 190 MB of rules and memo caches on the 174-mod pack (17 data versions), held
 * until ModernFix clears them after a minute without upgrades, or for the whole session without ModernFix.
 *
 * <p>The upgrade is a pure function of the file's content, its data version and the fixer (the game version and every
 * data fix registered, including mods' mixins into the fixes). So the result is stored once, under the SHA-256 of
 * the input and inside a directory named after a fingerprint of everything that can change a fix's output: game and
 * NeoForge version, every mod file (name, size, modification time, mod ids and versions), the fixer's fix list and
 * schemas, and the config files of the mods that apply mixins to the data fixers. The next load of the same file
 * reads the stored result and DataFixerUpper builds nothing.
 *
 * <p>Only files the template manager parsed itself are served (the parsed tag is private to that call, so nobody can
 * hold a reference into it). Files older than data version 703 are not stored: one fix before that picks a random
 * profession for old zombie villagers.
 */
public final class DfuCache {
    static final String FORMAT = "antimatter-dfu-1";
    /** EntityZombieVillagerTypeFix (schema 702) draws a random number: older inputs are not deterministic. */
    static final int MIN_VERSION = 703;
    private static final long MAX_DISK = 512L << 20;
    /** Serialized results waiting for the writer; above this a result is not stored now (the next load stores it). */
    private static final long MAX_PENDING = 32L << 20;
    private static final AtomicLong PENDING = new AtomicLong();

    private static final ThreadLocal<CompoundTag> FILE_TAG = new ThreadLocal<>();
    private static final Map<DataFixer, Path> DIRS = new IdentityHashMap<>();
    private static volatile Path root;
    private static final AtomicLong HITS = new AtomicLong(), MISSES = new AtomicLong(), STORED = new AtomicLong(),
            SKIPPED = new AtomicLong(), DISK = new AtomicLong(-1), HIT_NANOS = new AtomicLong();
    private static final ExecutorService WRITER = new ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), r -> {
        Thread t = new Thread(r, "Antimatter DFU cache writer");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });
    private static volatile String lastFingerprint = "not yet";

    static {
        ((ThreadPoolExecutor) WRITER).allowCoreThreadTimeOut(true);
    }

    private DfuCache() {
    }

    /** The game directory; set once at startup. */
    public static void init(Path gameDir) {
        root = gameDir.resolve(".antimatter").resolve("dfu");
    }

    /** The template manager parsed this tag from a file; only such tags are served from the cache. */
    public static void enterFile(CompoundTag tag) {
        FILE_TAG.set(tag);
    }

    public static void exitFile() {
        FILE_TAG.remove();
    }

    public static boolean fromFile(CompoundTag tag) {
        return FILE_TAG.get() == tag;
    }

    /**
     * The upgraded tag: the stored result for this exact input and fixer, or DataFixerUpper's (then stored).
     * Any failure of the cache itself turns the feature off and runs the upgrade the vanilla way.
     */
    public static CompoundTag upgrade(DataFixer fixer, CompoundTag in, int version, Supplier<CompoundTag> dfu) {
        int current = SharedConstants.getCurrentVersion().getDataVersion().getVersion();
        if (!Feature.MEM_DFU.on() || root == null || version >= current || version < MIN_VERSION) {
            return dfu.get();
        }
        Path file;
        byte[] key;
        try {
            Path dir = dirFor(fixer);
            if (dir == null) {
                SKIPPED.incrementAndGet();
                return dfu.get();
            }
            long t0 = System.nanoTime();
            key = digest(in, version);
            file = dir.resolve(HexFormat.of().formatHex(key) + ".nbt");
            CompoundTag hit = read(file, key, dir.getFileName().toString());
            if (hit != null) {
                HITS.incrementAndGet();
                HIT_NANOS.addAndGet(System.nanoTime() - t0);
                return hit;
            }
        } catch (Throwable t) {
            Guard.fail(Feature.MEM_DFU, t);
            return dfu.get();
        }
        CompoundTag out = dfu.get();
        MISSES.incrementAndGet();
        try {
            store(file, key, out);
        } catch (Throwable t) {
            Guard.fail(Feature.MEM_DFU, t);
        }
        return out;
    }

    /** SHA-256 of the data version and the tag's binary form. */
    static byte[] digest(CompoundTag in, int version) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (DataOutputStream out = new DataOutputStream(new DigestOutputStream(OutputStream.nullOutputStream(), md))) {
            out.writeUTF(FORMAT);
            out.writeInt(version);
            NbtIo.write(in, out);
        }
        return md.digest();
    }

    /** The stored result, or null when absent or not ours (other key or fingerprint: a hash collision would need both). */
    static CompoundTag read(Path file, byte[] key, String fingerprint) throws IOException {
        if (!Files.isRegularFile(file)) {
            return null;
        }
        CompoundTag w;
        try {
            w = NbtIo.readCompressed(file.toFile());
        } catch (IOException | RuntimeException e) {
            // Truncated or damaged (a crash while writing cannot leave one: files are moved into place whole). Windows
            // may refuse to delete it while somebody else reads it: then it is replaced or deleted later.
            file.toFile().delete();
            return null;
        }
        if (!(w.get("key") instanceof ByteArrayTag k) || !Arrays.equals(k.getAsByteArray(), key)
                || !fingerprint.equals(w.getString("fp")) || !w.contains("tag", 10)) {
            return null;
        }
        return w.getCompound("tag");
    }

    /** Serializes now (nobody can change the result between the upgrade and here), writes on a background thread. */
    static void store(Path file, byte[] key, CompoundTag out) throws IOException {
        if (DISK.get() > MAX_DISK) {
            return;
        }
        CompoundTag w = new CompoundTag();
        w.put("key", new ByteArrayTag(key));
        w.put("fp", StringTag.valueOf(file.getParent().getFileName().toString()));
        w.put("tag", out);
        ByteArrayOutputStream b = new ByteArrayOutputStream(1 << 16);
        try (DataOutputStream d = new DataOutputStream(b)) {
            NbtIo.write(w, d);
        }
        byte[] bytes = b.toByteArray();
        if (PENDING.addAndGet(bytes.length) > MAX_PENDING) {
            PENDING.addAndGet(-bytes.length);
            return;
        }
        WRITER.execute(() -> {
            try {
                Path tmp = file.resolveSibling(file.getFileName() + "." + Thread.currentThread().getId() + ".tmp");
                try (OutputStream o = new GZIPOutputStream(Files.newOutputStream(tmp), 1 << 16)) {
                    o.write(bytes);
                }
                try {
                    Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
                }
                STORED.incrementAndGet();
                DISK.addAndGet(Files.size(file));
            } catch (Throwable t) {
                Log.warn("Memory: could not store an upgraded structure file (" + t + ")");
            } finally {
                PENDING.addAndGet(-bytes.length);
            }
        });
    }

    /** The directory for this fixer's fingerprint; made (and stale fingerprints removed) on first use. */
    private static synchronized Path dirFor(DataFixer fixer) throws Exception {
        Path d = DIRS.get(fixer);
        if (d != null || DIRS.containsKey(fixer)) {
            return d;
        }
        String fp = DfuFingerprint.of(fixer);
        lastFingerprint = fp == null ? "unavailable" : fp;
        if (fp == null) {
            DIRS.put(fixer, null);
            Log.info("Memory: upgraded structure cache off for this fixer (no fingerprint)");
            return null;
        }
        d = root.resolve(fp);
        Files.createDirectories(d);
        DIRS.put(fixer, d);
        Path keep = d;
        WRITER.execute(() -> sweep(keep));
        return d;
    }

    /**
     * Keeps the directories of the three most recently used fingerprints (a player switching between two mod sets keeps
     * both) and removes older ones and leftover temp files; sums the disk use of this one.
     */
    private static void sweep(Path keep) {
        long total = 0;
        try {
            Files.setLastModifiedTime(keep, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis()));
            List<Path> dirs;
            try (Stream<Path> s = Files.list(keep.getParent())) {
                dirs = new ArrayList<>(s.filter(Files::isDirectory).toList());
            }
            dirs.sort((a, b) -> {
                try {
                    return Files.getLastModifiedTime(b).compareTo(Files.getLastModifiedTime(a));
                } catch (IOException e) {
                    return 0;
                }
            });
            for (int i = 3; i < dirs.size(); i++) {
                Path p = dirs.get(i);
                if (!p.equals(keep) && DIRS.values().stream().noneMatch(p::equals)) {
                    deleteTree(p);
                }
            }
        } catch (IOException e) {
            Log.warn("Memory: DFU cache sweep: " + e);
        }
        try (Stream<Path> s = Files.list(keep)) {
            for (Path p : s.toList()) {
                if (p.getFileName().toString().endsWith(".tmp")) {
                    Files.deleteIfExists(p);
                } else {
                    total += Files.size(p);
                }
            }
        } catch (IOException e) {
            Log.warn("Memory: DFU cache sweep: " + e);
        }
        DISK.set(total);
    }

    private static void deleteTree(Path p) throws IOException {
        try (Stream<Path> s = Files.walk(p)) {
            List<Path> all = new ArrayList<>(s.toList());
            for (int i = all.size() - 1; i >= 0; i--) {
                Files.deleteIfExists(all.get(i));
            }
        }
    }

    public static String line() {
        long h = HITS.get();
        return String.format(Locale.ROOT, "Upgraded structure files: %d served from disk (%.1f ms each), %d upgraded by DataFixerUpper and stored, %d not cached, %.1f MB on disk, fingerprint %s%s",
                h, h == 0 ? 0.0 : HIT_NANOS.get() / 1e6 / h, MISSES.get(), SKIPPED.get(), Math.max(0, DISK.get()) / 1e6, lastFingerprint,
                Feature.MEM_DFU.on() ? "" : " (off)");
    }

    /** Fingerprint of everything that can change what a data fix outputs. */
    static final class DfuFingerprint {
        private DfuFingerprint() {
        }

        /** Hex prefix of the SHA-256 over the parts, or null when a part cannot be read (the cache stays off). */
        static String of(DataFixer fixer) throws Exception {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            List<String> parts = new ArrayList<>();
            parts.add(FORMAT);
            parts.add(SharedConstants.getCurrentVersion().getName() + " " + SharedConstants.getCurrentVersion().getDataVersion().getVersion());
            parts.add("1.20.1 " + ee.vance.antimatter.early.AddOnFile.loader());
            parts.add("fixer " + fixer.getClass().getName());
            if (!fixerParts(fixer, parts)) {
                return null;
            }
            Set<String> dfuModIds = new TreeSet<>();
            if (!modParts(parts, dfuModIds)) {
                return null;
            }
            configParts(dfuModIds, parts);
            for (String p : parts) {
                md.update(p.getBytes(StandardCharsets.UTF_8));
                md.update((byte) 0);
            }
            return HexFormat.of().formatHex(md.digest()).substring(0, 20);
        }

        /** The fix list (class and version, in order) and the schemas (version and class). */
        private static boolean fixerParts(DataFixer fixer, List<String> out) {
            try {
                Object fixes = Internals.get(fixer, "globalList");
                Object schemas = Internals.get(fixer, "schemas");
                if (!(fixes instanceof List<?> l) || !(schemas instanceof Map<?, ?> m)) {
                    return false;
                }
                StringBuilder sb = new StringBuilder("fixes");
                for (Object f : l) {
                    sb.append(' ').append(f.getClass().getName()).append('@').append(((DataFix) f).getVersionKey());
                }
                out.add(sb.toString());
                sb = new StringBuilder("schemas");
                for (Map.Entry<?, ?> e : m.entrySet()) {
                    sb.append(' ').append(e.getKey()).append('=').append(e.getValue().getClass().getName());
                }
                out.add(sb.toString());
                return true;
            } catch (Throwable t) {
                Log.warn("Memory: DFU fingerprint: fixer not readable (" + t + ")");
                return false;
            }
        }

        /**
         * Every mod file (name, size, modification time, its mods and versions). Collects the ids of mods whose mixin
         * configs target the data fixer classes, whose config files then join the fingerprint.
         */
        private static boolean modParts(List<String> out, Set<String> dfuModIds) {
            Set<String> dfuConfigs = new TreeSet<>();
            try {
                for (org.spongepowered.asm.mixin.transformer.Config c : org.spongepowered.asm.mixin.Mixins.getConfigs()) {
                    for (String target : c.getConfig().getTargets()) {
                        String t = target.replace('/', '.');
                        if (t.startsWith("net.minecraft.util.datafix.") || t.startsWith("com.mojang.datafixers.")) {
                            dfuConfigs.add(c.getName());
                            break;
                        }
                    }
                }
            } catch (org.spongepowered.asm.service.ServiceNotAvailableError | ExceptionInInitializerError | NoClassDefFoundError noMixin) {
                // Without a loader Mixin does not run, so no mod can have changed the data fixers.
            } catch (Throwable t) {
                Log.warn("Memory: DFU fingerprint: mixin configs not readable (" + t + ")");
                return false;
            }
            List<String> files = new ArrayList<>();
            Set<String> matched = new TreeSet<>();
            for (var info : net.neoforged.fml.ModList.get().getModFiles()) {
                var file = info.getFile();
                StringBuilder sb = new StringBuilder("mod ");
                try {
                    sb.append(filePart(file.getFilePath()));
                } catch (IOException e) {
                    return false;
                }
                List<String> ids = new ArrayList<>();
                for (var m : info.getMods()) {
                    ids.add(m.getModId());
                    sb.append(' ').append(m.getModId()).append('=').append(m.getVersion());
                }
                // Only when a config looks for its mod: the list Antimatter makes itself on Fabric and without a loader has no
                // configs to tell, and then the cache stays off.
                if (!dfuConfigs.isEmpty()) try {
                    // FML 4 keeps the parsed mixin configs on the mod file, not on its info
                    Object cfgs = mixinConfigs(file, info);
                    for (Object rc : (List<?>) cfgs) {
                        String name = (String) rc.getClass().getMethod("config").invoke(rc);
                        if (dfuConfigs.contains(name)) {
                            dfuModIds.addAll(ids);
                            matched.add(name);
                        }
                    }
                } catch (ReflectiveOperationException | RuntimeException e) {
                    Log.warn("Memory: DFU fingerprint: mixin configs of " + sb + " not readable (" + e + ")");
                    return false;
                }
                files.add(sb.toString());
            }
            if (!matched.containsAll(dfuConfigs)) {
                // A data fixer mixin from outside the mod list (a loader or library config): its owner and settings are
                // unknown, so nothing proves the stored results still match. Off.
                Set<String> rest = new TreeSet<>(dfuConfigs);
                rest.removeAll(matched);
                rest.remove("antimatter.mixins.json");
                if (!rest.isEmpty()) {
                    Log.info("Memory: upgraded structure cache off: data fixer mixins with no known owner " + rest);
                    return false;
                }
            }
            files.sort(null);
            out.addAll(files);
            out.add("dfu mixin owners " + dfuModIds);
            return true;
        }

        /** Name, size and time of a mod's file. Null: the mod lies inside another mod's file, which has a line of its own (Fabric). */
        static String filePart(Path p) throws IOException {
            if (p == null) return "inside another file";
            return Files.isRegularFile(p) ? p.getFileName() + " " + Files.size(p) + " " + Files.getLastModifiedTime(p).toMillis() : String.valueOf(p.getFileName());
        }

        private static Object mixinConfigs(Object file, Object info) throws ReflectiveOperationException {
            for (Object o : new Object[]{file, info}) {
                try {
                    return o.getClass().getMethod("getMixinConfigs").invoke(o);
                } catch (NoSuchMethodException next) {
                    // the other holder
                }
            }
            throw new NoSuchMethodException("getMixinConfigs on " + file.getClass().getName() + " or " + info.getClass().getName());
        }

        /** Contents of the config files of the mods that change data fixers (their fixes may read them). */
        private static void configParts(Set<String> modIds, List<String> out) throws IOException {
            if (modIds.isEmpty()) {
                return;
            }
            Path dir = net.neoforged.fml.loading.FMLPaths.CONFIGDIR.get();
            List<Path> hit = new ArrayList<>();
            try (Stream<Path> s = Files.walk(dir, 3)) {
                for (Path p : s.filter(Files::isRegularFile).toList()) {
                    String n = dir.relativize(p).toString().toLowerCase(Locale.ROOT);
                    for (String id : modIds) {
                        if (n.startsWith(id.toLowerCase(Locale.ROOT)) && !n.endsWith(".bak")) {
                            hit.add(p);
                            break;
                        }
                    }
                }
            }
            hit.sort(null);
            for (Path p : hit) {
                MessageDigest md;
                try {
                    md = MessageDigest.getInstance("SHA-256");
                } catch (Exception e) {
                    throw new IOException(e);
                }
                out.add("config " + dir.relativize(p) + " " + HexFormat.of().formatHex(md.digest(Files.readAllBytes(p))));
            }
        }
    }
}
