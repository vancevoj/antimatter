package rip.antimatter.join;

import rip.antimatter.core.Feature;
import rip.antimatter.core.Guard;
import rip.antimatter.core.Log;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTSizeTracker;
import java.io.DataInputStream;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.math.BigInteger;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import java.util.stream.Stream;

/** Reuse an upgraded structure only after a second upgrade produces an equal tag. */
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

    private static String hex(byte[] digest) {
        return String.format("%064x", new BigInteger(1,digest));
    }

    private static NBTTagCompound read(Path file) throws IOException {
        try (DataInputStream input=new DataInputStream(new java.io.BufferedInputStream(Files.newInputStream(file)))) {
            return CompressedStreamTools.read(input,new NBTSizeTracker(64L<<20));
        }
    }

    public static NBTTagCompound upgrade(NBTTagCompound tag, int version, Supplier<NBTTagCompound> original) {
        int target = 1343;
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
                    NBTTagCompound served = read(file);
                    SERVE_NS.addAndGet(System.nanoTime() - t0);
                    SERVED.incrementAndGet();
                    return served;
                } catch (IOException damaged) {
                    VERIFIED.remove(key);
                    file.toFile().delete();
                }
            }
        } catch (Throwable t) {
            Guard.fail(Feature.TEMPLATE_CACHE, "templates", t);
            return original.get();
        }
        long t0 = System.nanoTime();
        NBTTagCompound out = original.get();
        UPGRADE_NS.addAndGet(System.nanoTime() - t0);
        UPGRADED.incrementAndGet();
        try {
            if (Files.isRegularFile(file)) {
                NBTTagCompound stored = read(file);
                if (stored.equals(out)) {
                    if (VERIFIED.add(key)) {
                        PROVEN.incrementAndGet();
                        Files.write(dir().resolve("verified.txt"), (key + "\n").getBytes(StandardCharsets.UTF_8),
                                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                    }
                } else {
                    wipe("an upgraded template differed from the stored one");
                }
            } else {
                Path tmp = dir().resolve(key + "." + Thread.currentThread().getId() + ".tmp");
                try {
                    CompressedStreamTools.write(out, tmp.toFile());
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
            Guard.fail(Feature.TEMPLATE_CACHE, "templates", t);
        }
        return out;
    }

    static String key(NBTTagCompound tag, int version, int target) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            CompressedStreamTools.write(tag, out);
        }
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        md.update(bytes.toByteArray());
        return hex(md.digest()).substring(0, 40) + "-" + version + "-" + target;
    }

    private static Path dir() throws Exception {
        Path d = dir;
        if (d == null) {
            synchronized (TemplateCache.class) {
                d = dir;
                if (d == null) {
                    d = rip.antimatter.core.Config.directory().getParent().resolve("antimatter").resolve("templates").resolve(environment());
                    Files.createDirectories(d);
                    Path v = d.resolve("verified.txt");
                    if (Files.isRegularFile(v)) {
                        for (String line : Files.readAllLines(v, StandardCharsets.UTF_8)) {
                            if (!line.trim().isEmpty()) {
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

    private static String environment() throws Exception {
        String sb = rip.antimatter.bench.Edition.environment();
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        return hex(md.digest(sb.getBytes(StandardCharsets.UTF_8))).substring(0, 16);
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
        Guard.off(Feature.TEMPLATE_CACHE, why);
    }

    public static String report() {
        return String.format("Structure template cache: %d upgraded (%.0f ms), %d served (%.0f ms), %d stored, %d proven%s",
                UPGRADED.get(), UPGRADE_NS.get() / 1e6, SERVED.get(), SERVE_NS.get() / 1e6, STORED.get(), PROVEN.get(),
                Feature.TEMPLATE_CACHE.on() ? "" : " (off)");
    }
}
