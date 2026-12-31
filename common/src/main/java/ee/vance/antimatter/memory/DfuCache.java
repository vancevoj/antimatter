package ee.vance.antimatter.memory;

import ee.vance.antimatter.core.Feature;
import net.minecraft.nbt.CompoundTag;

import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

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
    private static final ThreadLocal<CompoundTag> FILE_TAG = new ThreadLocal<>();
    private static volatile Path root;
    private static final AtomicLong HITS = new AtomicLong(), MISSES = new AtomicLong(), SKIPPED = new AtomicLong(), DISK = new AtomicLong(-1), HIT_NANOS = new AtomicLong();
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

    public static String line() {
        long h = HITS.get();
        return String.format(Locale.ROOT, "Upgraded structure files: %d served from disk (%.1f ms each), %d upgraded by DataFixerUpper and stored, %d not cached, %.1f MB on disk, fingerprint %s%s",
                h, h == 0 ? 0.0 : HIT_NANOS.get() / 1e6 / h, MISSES.get(), SKIPPED.get(), Math.max(0, DISK.get()) / 1e6, lastFingerprint,
                Feature.MEM_DFU.on() ? "" : " (off)");
    }
}
