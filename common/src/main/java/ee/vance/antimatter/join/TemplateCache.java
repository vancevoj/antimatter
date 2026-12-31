package ee.vance.antimatter.join;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * Structure templates saved by an older game version (most mods' structure files) are run through DataFixerUpper
 * every time a session first uses them. On the 174-mod pack that happens on the server thread while the chunks
 * around a joining player load (a jigsaw piece in a saved chunk needs its template's size), and again for every
 * structure met while exploring.
 *
 * <p>The upgraded template is kept on disk, keyed by the SHA-256 of the template as stored, its data version and the
 * game's. It is served only after it was proven: the first time an entry is seen again, the upgrade runs anyway and
 * must give an equal tag; from then on that entry skips the upgrade. A different result wipes the whole cache and
 * switches the feature off for the session. A different mod set, game version or NeoForge version uses a new cache.
 */
public final class TemplateCache {
    private static volatile Path dir;
    private static volatile boolean broken;
    private static final Set<String> VERIFIED = ConcurrentHashMap.newKeySet();
    private static final AtomicInteger STORED = new AtomicInteger();
    private static final AtomicInteger PROVEN = new AtomicInteger();
    private static final AtomicInteger SERVED = new AtomicInteger();
    private static final AtomicInteger UPGRADED = new AtomicInteger();
    private static final AtomicLong UPGRADE_NS = new AtomicLong();
    private static final AtomicLong SERVE_NS = new AtomicLong();

    private TemplateCache() {
    }

    /** In place of DataFixTypes.STRUCTURE.updateToCurrentVersion inside StructureTemplateManager.readStructure. */
    public static CompoundTag upgrade(CompoundTag tag, int version, Supplier<CompoundTag> original) {
        int target = SharedConstants.getCurrentVersion().getDataVersion().getVersion();
        if (!Feature.TEMPLATE_CACHE.on() || broken || version >= target) {
            return original.get();
        }
        String key;
        Path file;
        try {
            key = key(tag, version, target);
            file = dir().resolve(key + ".nbt");
            if (VERIFIED.contains(key) && Files.isRegularFile(file)) {
                long t0 = System.nanoTime();
                try {
                    CompoundTag served = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
                    SERVE_NS.addAndGet(System.nanoTime() - t0);
                    SERVED.incrementAndGet();
                    return served;
                } catch (IOException damaged) {
                    VERIFIED.remove(key);
                    file.toFile().delete();
                }
            }
        } catch (Throwable t) {
            Guard.fail(Feature.TEMPLATE_CACHE, t);
            return original.get();
        }
        long t0 = System.nanoTime();
        CompoundTag out = original.get();
        UPGRADE_NS.addAndGet(System.nanoTime() - t0);
        UPGRADED.incrementAndGet();
        try {
            if (Files.isRegularFile(file)) {
                CompoundTag stored = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
                if (stored.equals(out)) {
                    if (VERIFIED.add(key)) {
                        PROVEN.incrementAndGet();
                        Files.writeString(dir().resolve("verified.txt"), key + "\n", StandardCharsets.UTF_8,
                                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                    }
                } else {
                    wipe("an upgraded template differed from the stored one");
                }
            } else {
                Path tmp = dir().resolve(key + "." + Thread.currentThread().threadId() + ".tmp");
                try {
                    NbtIo.writeCompressed(out, tmp);
                    Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                    STORED.incrementAndGet();
                } finally {
                    tmp.toFile().delete();
                }
            }
        } catch (IOException busy) {
            // Windows refuses while another program (a virus scanner) or another thread has the file open, and a power cut
            // can leave a damaged one. No reason to switch the cache off: it is made again the next time.
            file.toFile().delete();
        } catch (Throwable t) {
            Guard.fail(Feature.TEMPLATE_CACHE, t);
        }
        return out;
    }

    static String key(CompoundTag tag, int version, int target) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            NbtIo.write(tag, out);
        }
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        md.update(bytes.toByteArray());
        return HexFormat.of().formatHex(md.digest()).substring(0, 40) + "-" + version + "-" + target;
    }

    private static Path dir() throws Exception {
        Path d = dir;
        if (d == null) {
            synchronized (TemplateCache.class) {
                d = dir;
                if (d == null) {
                    d = net.neoforged.fml.loading.FMLPaths.GAMEDIR.get().resolve(".antimatter").resolve("templates").resolve(environment());
                    Files.createDirectories(d);
                    Path v = d.resolve("verified.txt");
                    if (Files.isRegularFile(v)) {
                        for (String line : Files.readAllLines(v, StandardCharsets.UTF_8)) {
                            if (!line.isBlank()) {
                                VERIFIED.add(line.trim());
                            }
                        }
                    }
                    dir = d;
                }
            }
        }
        return d;
    }

    /** Game, data and NeoForge versions plus every mod and its version: any change starts a new cache. */
    private static String environment() throws Exception {
        StringBuilder sb = new StringBuilder();
        sb.append(SharedConstants.getCurrentVersion().getName()).append('|').append(SharedConstants.getCurrentVersion().getDataVersion().getVersion());
        net.neoforged.fml.ModList.get().getMods().stream()
                .map(m -> m.getModId() + "@" + m.getVersion())
                .sorted()
                .forEach(s -> sb.append('|').append(s));
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(md.digest(sb.toString().getBytes(StandardCharsets.UTF_8))).substring(0, 16);
    }

    private static void wipe(String why) {
        broken = true;
        Log.warn("Structure template cache: " + why + "; deleting it and upgrading templates the vanilla way this session");
        try (Stream<Path> s = Files.list(dir())) {
            for (Path p : (Iterable<Path>) s::iterator) {
                Files.deleteIfExists(p);
            }
        } catch (Throwable t) {
            Log.warn("Structure template cache: could not delete: " + t);
        }
        VERIFIED.clear();
        Guard.disable(Feature.TEMPLATE_CACHE, why);
    }

    public static String report() {
        return String.format("Structure template cache: %d upgraded (%.0f ms), %d served (%.0f ms), %d stored, %d proven%s",
                UPGRADED.get(), UPGRADE_NS.get() / 1e6, SERVED.get(), SERVE_NS.get() / 1e6, STORED.get(), PROVEN.get(),
                Feature.TEMPLATE_CACHE.on() ? "" : " (off)");
    }
}
