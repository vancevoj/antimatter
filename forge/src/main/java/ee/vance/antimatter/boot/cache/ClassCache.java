package ee.vance.antimatter.boot.cache;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.MappedByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.zip.CRC32C;

/**
 * Content-addressed cache of transformed classes (design D5, matter/design/40 section 2.2), in-JVM.
 *
 * <p>Key: the global fingerprint (every mod jar, every library on the launch path, loader versions, JVM) plus the
 * decision log (every Mixin config's final target to mixins mapping, i.e. every plugin's shouldApplyMixin answer), and
 * per class the input bytes (length and CRC32C). A class is served from the cache only after a later launch
 * transformed it live again and got the same bytes (Mixin's per-launch session id normalized): launch 1 stores,
 * launch 2 verifies, launch 3 on serves. Any mismatch deletes the whole cache.
 *
 * <p>Never cached: classes Mixin or MixinExtras generate at run time and classes that reference them (Args, anonymous
 * inner classes, LocalRef implementations), classes transformed for any reason other than class loading, classes
 * whose mixins come from a config plugin with a real preApply or postApply (side effects), and everything loaded
 * before Mixin finished preparing its configs.
 *
 * <p>Served classes that had mixins applied are announced to Mixin's class metadata (methods, fields, interfaces
 * the mixins added), so mixins applied live later to their subclasses resolve exactly as without the cache.
 */
public final class ClassCache implements Function<Object[], Object> {
    private static final int FORMAT = 1;
    private static final int MAGIC = 0x414d4343;
    static final byte F_CHANGED = 1, F_MIXED = 2, F_UNCACHEABLE = 4, F_VERIFIED = 8;
    private static final String MERGED = "Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;";
    private static final String[] GENERATED = {"org/spongepowered/asm/synthetic/", "$Anonymous$", "/generated/"};

    record Entry(int inLen, int inCrc, byte flags, long off, int len, int session) {
        Entry with(byte f) {
            return new Entry(inLen, inCrc, (byte) (flags | f), off, len, session);
        }
    }

    private static ClassCache instance;

    private final Path dir;
    private final String fingerprint;
    private final Map<String, Entry> old = new HashMap<>();
    private final ConcurrentHashMap<String, Entry> fresh = new ConcurrentHashMap<>();
    private final List<String> sessions = new ArrayList<>();
    private String storedDigest = "";
    private String digest = "";
    private int sessionIndex = -1;
    private String sessionId = "";
    private FileChannel data;
    private MappedByteBuffer oldData;
    private long dataSize;
    private final Object dataLock = new Object();
    private volatile boolean ready;
    private volatile boolean serving;
    private volatile boolean disabled;
    private final ThreadLocal<Boolean> guard = ThreadLocal.withInitial(() -> false);
    /** Classes this thread is transforming live, innermost last (Mixin can load classes while it transforms). */
    private final ThreadLocal<java.util.ArrayDeque<Frame>> live = ThreadLocal.withInitial(java.util.ArrayDeque::new);

    private record Frame(String name, Entry verify, long start) {
    }
    private final MixinBridge mixin = new MixinBridge();

    final AtomicInteger hits = new AtomicInteger();
    final AtomicInteger stored = new AtomicInteger();
    final AtomicInteger verified = new AtomicInteger();
    final AtomicInteger mismatched = new AtomicInteger();
    final AtomicInteger refused = new AtomicInteger();
    final AtomicInteger early = new AtomicInteger();
    final AtomicLong liveNanos = new AtomicLong();
    final AtomicLong servedBytes = new AtomicLong();
    private final List<String> mismatches = Collections.synchronizedList(new ArrayList<>());
    private double readyAt = -1;

    private ClassCache(Path dir, String fingerprint) {
        this.dir = dir;
        this.fingerprint = fingerprint;
    }

    // ------------------------------------------------------------------ install

    /** On, and not a development environment (classes there change with every build). */
    static boolean wanted() {
        if (!Feature.BOOT_CLASSCACHE.on()) {
            return false;
        }
        try {
            if (!net.minecraftforge.fml.loading.FMLLoader.isProduction()) {
                Log.info("Class cache: development environment, staying off");
                return false;
            }
        } catch (Throwable t) {
            return false;
        }
        return true;
    }

    /** Called by {@link TransformFront#install} once its hook is in place, before game classes load. */
    static ClassCache create() {
        if (instance != null) {
            return instance;
        }
        try {
            Path dir = net.minecraftforge.fml.loading.FMLPaths.GAMEDIR.get().resolve(".antimatter").resolve("classcache");
            long t0 = System.nanoTime();
            String fp = Fingerprint.compute();
            ClassCache c = new ClassCache(dir, fp);
            c.open();
            instance = c;
            ee.vance.antimatter.early.AtExit.add("class cache", c::save);
            Log.info(String.format("Class cache: %d entries for this pack (%d verified), fingerprint %s, set up in %.0f ms",
                    c.old.size(), c.old.values().stream().filter(e -> (e.flags & F_VERIFIED) != 0).count(), fp.substring(0, 12),
                    (System.nanoTime() - t0) / 1e6));
            return c;
        } catch (Throwable t) {
            Guard.fail(Feature.BOOT_CLASSCACHE, t);
            return null;
        }
    }

    public static ClassCache get() {
        return instance;
    }

    /** A clean quit: the next launch may trust what this one served. */
    public static void cleanExit() {
        ClassCache c = instance;
        if (c != null) {
            try {
                Files.deleteIfExists(c.dir.resolve("in-use"));
            } catch (IOException ignored) {
            }
        }
    }

    private void open() throws IOException {
        Files.createDirectories(dir);
        Path inUse = dir.resolve("in-use");
        if (Files.exists(inUse)) {
            Log.warn("Class cache: the last launch that used it did not quit cleanly; rebuilding it");
            wipe();
        }
        readIndex();
        data = FileChannel.open(dir.resolve("data.bin"), StandardOpenOption.CREATE, StandardOpenOption.READ, StandardOpenOption.WRITE);
        dataSize = data.size();
        if (dataSize > 0 && !old.isEmpty()) {
            oldData = data.map(FileChannel.MapMode.READ_ONLY, 0, dataSize);
        }
        Files.writeString(inUse, Long.toString(ProcessHandle.current().pid()));
    }

    private void wipe() throws IOException {
        for (String f : new String[] {"index.bin", "data.bin", "in-use"}) {
            Files.deleteIfExists(dir.resolve(f));
        }
        old.clear();
        sessions.clear();
        storedDigest = "";
    }

    private void readIndex() {
        Path idx = dir.resolve("index.bin");
        if (!Files.isRegularFile(idx)) {
            return;
        }
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(idx), 1 << 16))) {
            if (in.readInt() != MAGIC || in.readInt() != FORMAT) {
                throw new IOException("format");
            }
            String fp = in.readUTF();
            String dg = in.readUTF();
            int ns = in.readInt();
            List<String> ss = new ArrayList<>();
            for (int i = 0; i < ns; i++) {
                ss.add(in.readUTF());
            }
            int n = in.readInt();
            if (!fp.equals(fingerprint)) {
                Log.info("Class cache: mods or libraries changed, starting a new cache");
                wipe();
                return;
            }
            for (int i = 0; i < n; i++) {
                String name = in.readUTF();
                old.put(name, new Entry(in.readInt(), in.readInt(), in.readByte(), in.readLong(), in.readInt(), in.readInt()));
            }
            sessions.addAll(ss);
            storedDigest = dg;
        } catch (IOException e) {
            Log.warn("Class cache: unreadable index (" + e + "), starting a new cache");
            try {
                wipe();
            } catch (IOException ignored) {
            }
        }
    }

    // ------------------------------------------------------------------ hook

    @Override
    public Object apply(Object[] a) {
        if (disabled || guard.get()) {
            return null;
        }
        guard.set(true);
        try {
            byte[] in = (byte[]) a[0];
            String name = (String) a[1];
            if (!"classloading".equals(a[2]) || in == null || in.length == 0) {
                return null;
            }
            return a[3] == null ? lookup(in, name) : store(in, name, (byte[]) a[3]);
        } catch (Throwable t) {
            fail(t);
            return null;
        } finally {
            guard.set(false);
        }
    }

    private Object lookup(byte[] in, String name) throws Throwable {
        long now = System.nanoTime();
        if (!ready && !becomeReady()) {
            live.get().addLast(new Frame(name, null, now));
            return null;
        }
        Entry e = old.get(name);
        if (e == null || e.inLen != in.length || e.inCrc != crc(in)) {
            live.get().addLast(new Frame(name, null, now));
            return null;
        }
        if ((e.flags & F_UNCACHEABLE) != 0) {
            fresh.put(name, e);
            live.get().addLast(new Frame(name, null, now));
            return null;
        }
        if (!serving || (e.flags & F_VERIFIED) == 0) {
            live.get().addLast(new Frame(name, e, now));
            return null;
        }
        byte[] out = (e.flags & F_CHANGED) != 0 ? MixinBridge.toSession(read(e), sessionOf(e), sessionId) : in;
        if ((e.flags & F_MIXED) != 0) {
            mixin.announce(name, out);
        }
        fresh.put(name, e);
        hits.incrementAndGet();
        servedBytes.addAndGet(out.length);
        return out;
    }

    private Object store(byte[] in, String name, byte[] out) throws Exception {
        java.util.ArrayDeque<Frame> stack = live.get();
        Frame f = null;
        while (!stack.isEmpty()) {
            Frame top = stack.pollLast();
            if (top.name.equals(name)) {
                f = top;
                break;
            }
        }
        if (f == null) {
            return null;
        }
        liveNanos.addAndGet(System.nanoTime() - f.start);
        if (!ready) {
            early.incrementAndGet();
            return null;
        }
        Entry v = f.verify;
        if (v != null) {
            byte[] cached = (v.flags & F_CHANGED) != 0 ? read(v) : in;
            if (MixinBridge.sameModuloSession(cached, sessionOf(v), out, sessionId)) {
                fresh.put(name, v.with(F_VERIFIED));
                verified.incrementAndGet();
            } else {
                mismatched.incrementAndGet();
                if (mismatches.size() < 40) {
                    mismatches.add(name);
                    if (Boolean.getBoolean("antimatter.boot.classcacheDump")) {
                        Path d = dir.resolve("mismatch");
                        Files.createDirectories(d);
                        Files.write(d.resolve(name + ".stored.class"), MixinBridge.toSession(cached, sessionOf(v), sessionId));
                        Files.write(d.resolve(name + ".live.class"), out);
                    }
                }
            }
            return null;
        }
        byte flags = 0;
        boolean changed = out != in && !java.util.Arrays.equals(in, out);
        if (changed) {
            flags |= F_CHANGED;
            String text = new String(out, StandardCharsets.ISO_8859_1);
            for (String g : GENERATED) {
                if (text.contains(g)) {
                    flags |= F_UNCACHEABLE;
                    break;
                }
            }
            if (text.contains(MERGED)) {
                flags |= F_MIXED;
                if (mixin.hasSideEffects(name)) {
                    flags |= F_UNCACHEABLE;
                }
            }
        }
        if ((flags & F_UNCACHEABLE) != 0) {
            refused.incrementAndGet();
            fresh.put(name, new Entry(in.length, crc(in), flags, 0, 0, sessionIndex));
            return null;
        }
        long off = 0;
        int len = 0;
        if (changed) {
            off = append(out);
            len = out.length;
        }
        fresh.put(name, new Entry(in.length, crc(in), flags, off, len, sessionIndex));
        stored.incrementAndGet();
        return null;
    }

    /** Mixin has prepared every config: fix the decision log and decide whether stored entries may be used. */
    private synchronized boolean becomeReady() throws Exception {
        if (ready) {
            return true;
        }
        if (!mixin.allConfigsPrepared()) {
            return false;
        }
        digest = mixin.decisionDigest();
        sessionId = mixin.sessionId();
        sessions.add(sessionId);
        sessionIndex = sessions.size() - 1;
        if (!old.isEmpty() && !digest.equals(storedDigest)) {
            Log.info("Class cache: a mixin config decided differently than when the cache was built (config or mod change); starting a new cache");
            old.clear();
        }
        serving = !old.isEmpty();
        readyAt = ee.vance.antimatter.boot.BootClock.now();
        ready = true;
        ee.vance.antimatter.boot.BootClock.mark("classcache.ready");
        return true;
    }

    private String sessionOf(Entry e) {
        return e.session >= 0 && e.session < sessions.size() ? sessions.get(e.session) : "";
    }

    private static int crc(byte[] b) {
        CRC32C c = new CRC32C();
        c.update(b, 0, b.length);
        return (int) c.getValue();
    }

    private byte[] read(Entry e) {
        byte[] b = new byte[e.len];
        oldData.get((int) e.off, b);
        return b;
    }

    private long append(byte[] b) throws IOException {
        synchronized (dataLock) {
            long off = dataSize;
            ByteBuffer buf = ByteBuffer.wrap(b);
            long pos = off;
            while (buf.hasRemaining()) {
                pos += data.write(buf, pos);
            }
            dataSize = pos;
            return off;
        }
    }

    private void fail(Throwable t) {
        disabled = true;
        TransformFront.detach(this);
        Guard.fail(Feature.BOOT_CLASSCACHE, t);
        try {
            wipe();
        } catch (IOException ignored) {
        }
    }

    // ------------------------------------------------------------------ save

    private synchronized void save() {
        try {
            if (disabled) {
                return;
            }
            Log.info(report());
            if (mismatched.get() > 0) {
                Log.warn("Class cache: " + mismatched.get() + " classes transformed differently than stored, e.g. " + mismatches
                        + "; the cache is deleted and rebuilt next launch");
                wipe();
                return;
            }
            if (!ready) {
                return;
            }
            Map<String, Entry> all = new HashMap<>(old);
            all.putAll(fresh);
            Path tmp = dir.resolve("index.tmp");
            try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(tmp), 1 << 16))) {
                out.writeInt(MAGIC);
                out.writeInt(FORMAT);
                out.writeUTF(fingerprint);
                out.writeUTF(digest);
                out.writeInt(sessions.size());
                for (String s : sessions) {
                    out.writeUTF(s);
                }
                out.writeInt(all.size());
                for (Map.Entry<String, Entry> me : all.entrySet()) {
                    Entry e = me.getValue();
                    out.writeUTF(me.getKey());
                    out.writeInt(e.inLen);
                    out.writeInt(e.inCrc);
                    out.writeByte(e.flags);
                    out.writeLong(e.off);
                    out.writeInt(e.len);
                    out.writeInt(e.session);
                }
            }
            data.force(false);
            Files.move(tmp, dir.resolve("index.bin"), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (Throwable t) {
            Log.warn("Class cache: could not save (" + t + ")");
        } finally {
            closeQuietly();
        }
    }

    private void closeQuietly() {
        try {
            if (data != null) {
                data.close();
            }
        } catch (IOException ignored) {
        }
    }

    public String report() {
        return String.format("Class cache: %s; served %d classes (%.1f MB), verified %d, mismatched %d, stored %d, refused %d, before Mixin was ready %d, live transform time %.1f s, ready at %.2f s",
                disabled ? "off after a failure" : serving ? "serving" : "building", hits.get(), servedBytes.get() / 1e6, verified.get(),
                mismatched.get(), stored.get(), refused.get(), early.get(), liveNanos.get() / 1e9, readyAt);
    }
}
