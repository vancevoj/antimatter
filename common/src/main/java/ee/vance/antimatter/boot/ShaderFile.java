package ee.vance.antimatter.boot;

import com.mojang.blaze3d.pipeline.ShaderSource;
import com.mojang.renderpearl.api.device.DeviceInfo;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import net.minecraft.SharedConstants;
import net.minecraft.client.renderer.ShaderDefines;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;
import net.neoforged.fml.loading.FMLPaths;
import org.lwjgl.Version;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.shaderc.ShadercIncludeResult;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.CRC32;
import java.util.zip.CRC32C;

/**
 * The game's shaders in the form the graphics card's driver takes (SPIR-V), kept on disk. The game compiles about five hundred of them from
 * text at every start and every reload; the result depends on nothing but the text, what it includes, the defines, three facts about the
 * card and the compiler, and all of that is the key here. Another resource pack, another option or another driver simply asks for other keys.
 */
public final class ShaderFile {
    private static final int MAGIC = 0x414D5350, MOST = 48 << 20;
    private static final Pattern INCLUDE = Pattern.compile("#\\s*include\\b[ \\t]*(?:<([^>\\n]*)>|\"([^\"\\n]*)\"|(.*))");

    /** Two checksums that have nothing in common, and the length of what went in. */
    private record Key(long sums, int length) {
    }

    private static final class Sum {
        final CRC32 a = new CRC32();
        final CRC32C b = new CRC32C();
        int length;

        void add(byte[] x) {
            a.update(x, 0, x.length);
            b.update(x, 0, x.length);
            a.update(length = length * 31 + x.length);
            b.update(length);
        }

        void add(String s) {
            add(s.getBytes(StandardCharsets.UTF_8));
        }

        Key key() {
            return new Key(a.getValue() << 32 | b.getValue(), length);
        }
    }

    /** A text and the names of what it includes; null names: an include we cannot follow. */
    private record Text(byte[] bytes, List<String> includes) {
        static Text of(String s) {
            List<String> names = new ArrayList<>();
            Matcher m = INCLUDE.matcher(s);
            while (m.find()) {
                String n = m.group(1) != null ? m.group(1) : m.group(2);
                if (n == null) return new Text(s.getBytes(StandardCharsets.UTF_8), null);
                names.add(n);
            }
            return new Text(s.getBytes(StandardCharsets.UTF_8), names);
        }
    }

    /** What the texts of one resource reload look like. */
    private static final class Source {
        final Map<String, Text> includes = new ConcurrentHashMap<>();
        final Map<String, Text> texts = Collections.synchronizedMap(new IdentityHashMap<>());
    }

    private static final Text NONE = new Text(new byte[0], List.of());
    private static final Map<ShaderSource, Source> SOURCES = new IdentityHashMap<>();
    private static final Map<Key, byte[]> FRESH = new ConcurrentHashMap<>();
    private static final Set<Key> USED = ConcurrentHashMap.newKeySet();
    /** Modules that came from the file: they were checked when they were made. */
    private static final Set<Long> CHECKED = ConcurrentHashMap.newKeySet();
    private static Map<Key, int[]> index;
    private static byte[] data;
    private static int hits, misses;

    private ShaderFile() {
    }

    public interface Compile {
        ByteBuffer run() throws Exception;
    }

    public static ByteBuffer get(String name, String text, ShaderType type, ShaderDefines defines, ShaderSource source, DeviceInfo device, Compile game) throws Exception {
        Key k = null;
        if (Feature.SHADER_CACHE.on()) {
            try {
                k = key(name, text, type, defines, source, device);
                ByteBuffer had = k == null ? null : read(k);
                if (had != null) return had;
            } catch (RuntimeException e) {
                Guard.fail(Feature.SHADER_CACHE, e);
                k = null;
            }
        }
        ByteBuffer made = game.run();
        if (k != null && made != null) {
            byte[] copy = new byte[made.remaining()];
            made.duplicate().get(copy);
            FRESH.put(k, copy);
            later();
        }
        return made;
    }

    /** True once for a module that came from the file. */
    public static boolean checked(ByteBuffer spirv) {
        return CHECKED.remove(MemoryUtil.memAddress(spirv));
    }

    private static Key key(String name, String text, ShaderType type, ShaderDefines defines, ShaderSource source, DeviceInfo device) {
        Source s;
        synchronized (SOURCES) {
            s = SOURCES.get(source);
            if (s == null) {
                if (SOURCES.size() > 3) SOURCES.clear();   // old reloads
                SOURCES.put(source, s = new Source());
            }
        }
        Sum sum = new Sum();
        sum.add(name + '\n' + type + '\n' + device.isZZeroToOne() + device.hintsAndWorkarounds().isExplicitDepthRequired() + device.features().shaderDrawParameters());
        for (Map.Entry<String, String> e : defines.values().entrySet()) sum.add(e.getKey() + ' ' + e.getValue());
        sum.add("-");
        for (String f : defines.flags().stream().sorted().toList()) sum.add(f);
        Text t = s.texts.computeIfAbsent(text, Text::of);
        sum.add(t.bytes);
        Set<String> seen = new LinkedHashSet<>();
        return follow(sum, t, s, source, seen) ? sum.key() : null;
    }

    private static boolean follow(Sum sum, Text t, Source s, ShaderSource source, Set<String> seen) {
        if (t.includes == null) return false;
        for (String n : t.includes) {
            if (!seen.add(n)) continue;
            Text i = s.includes.computeIfAbsent(n, x -> {
                Identifier id = Identifier.tryParse(x);
                ShaderSource.CachedIncludeSource c = id == null ? null : source.getInclude(id);
                if (c == null) return NONE;
                // .content() scans for a NUL with no length bound (memByteBufferNT1),
                // but the game's include buffers are allocated with memUTF8(..., false):
                // wrap by the recorded length instead of scanning for a terminator.
                ShadercIncludeResult r = ShadercIncludeResult.create(c.includeResultPtr());
                ByteBuffer b = MemoryUtil.memByteBuffer(MemoryUtil.memGetAddress(r.address() + ShadercIncludeResult.CONTENT), (int) r.content_length());
                return b == null ? NONE : Text.of(MemoryUtil.memUTF8(b));
            });
            if (i == NONE) return false;   // the game's own error message, please
            sum.add(n);
            sum.add(i.bytes);
            if (!follow(sum, i, s, source, seen)) return false;
        }
        return true;
    }

    private static Path path() {
        return FMLPaths.GAMEDIR.get().resolve(".antimatter").resolve("shaders-" + SharedConstants.getCurrentVersion().id() + ".bin");
    }

    private static String made() {
        return SharedConstants.getCurrentVersion().id() + ' ' + Version.getVersion();
    }

    /** Reads the file once; it is let go of some seconds later. */
    private static synchronized void open() {
        if (index != null) return;
        Map<Key, int[]> in = new HashMap<>();
        byte[] all = null;
        Path p = path();
        try {
            if (Files.isRegularFile(p) && Files.size(p) < Integer.MAX_VALUE - 64) {
                all = Files.readAllBytes(p);
                ByteBuffer b = ByteBuffer.wrap(all);
                byte[] who = new byte[b.getInt() == MAGIC ? b.getInt() : -1];
                b.get(who);
                if (new String(who, StandardCharsets.UTF_8).equals(made())) {
                    int count = b.getInt();
                    for (int i = 0; i < count; i++) {
                        Key k = new Key(b.getLong(), b.getInt());
                        int crc = b.getInt(), length = b.getInt();
                        if (length <= 0 || length > b.remaining()) throw new IOException("cut off");
                        in.put(k, new int[]{b.position(), length, crc});
                        b.position(b.position() + length);
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            Log.info("The kept shaders cannot be read, they are made again: " + e);
        }
        data = all;
        index = in;
        later();
    }

    private static ByteBuffer read(Key k) {
        byte[] from = FRESH.get(k);
        int at = 0, length = from == null ? 0 : from.length;
        if (from == null) {
            int[] e;
            synchronized (ShaderFile.class) {
                open();
                e = index.get(k);
                from = data;
            }
            if (e != null) {
                CRC32C c = new CRC32C();
                c.update(from, e[0], e[1]);
                if ((int) c.getValue() != e[2]) e = null;
            }
            if (e == null) {
                synchronized (ShaderFile.class) {
                    misses++;
                }
                return null;
            }
            at = e[0];
            length = e[1];
            synchronized (ShaderFile.class) {
                hits++;
            }
        }
        USED.add(k);
        ByteBuffer out = MemoryUtil.memAlloc(length);
        out.put(0, from, at, length);
        CHECKED.add(MemoryUtil.memAddress(out));
        return out;
    }

    private static boolean waiting;

    private static synchronized void later() {
        if (waiting) return;
        waiting = true;
        CompletableFuture.delayedExecutor(6, TimeUnit.SECONDS, Util.ioPool()).execute(ShaderFile::loaded);
    }

    /** Some seconds after the first shader was asked for: what is new goes into the file, and the memory is free again. */
    static void loaded() {
        Map<Key, byte[]> write = null;
        synchronized (ShaderFile.class) {
            waiting = false;
            if (index == null && FRESH.isEmpty()) return;
            if (hits + misses > 0) Log.info("Shaders: " + hits + " from the last start, " + FRESH.size() + " compiled");
            hits = misses = 0;
            if (!FRESH.isEmpty()) {
                open();
                waiting = false;
                write = new LinkedHashMap<>(FRESH);
                long size = 0;
                for (byte[] b : write.values()) size += b.length;
                for (boolean used : new boolean[]{true, false}) {   // what nobody asked for this time stays while there is room
                    for (Map.Entry<Key, int[]> e : index.entrySet()) {
                        if (USED.contains(e.getKey()) != used || write.containsKey(e.getKey()) || size + e.getValue()[1] > MOST) continue;
                        byte[] b = new byte[e.getValue()[1]];
                        System.arraycopy(data, e.getValue()[0], b, 0, b.length);
                        write.put(e.getKey(), b);
                        size += b.length;
                    }
                }
            }
            index = null;
            data = null;
            FRESH.clear();
            USED.clear();
            CHECKED.clear();
        }
        synchronized (SOURCES) {
            SOURCES.clear();
        }
        if (write != null) save(write);
    }

    private static void save(Map<Key, byte[]> all) {
        Path p = path(), part = p.resolveSibling(p.getFileName() + ".part");
        byte[] who = made().getBytes(StandardCharsets.UTF_8);
        int size = 12 + who.length;
        for (byte[] b : all.values()) size += 20 + b.length;
        ByteBuffer out = ByteBuffer.allocate(size).putInt(MAGIC).putInt(who.length).put(who).putInt(all.size());
        for (Map.Entry<Key, byte[]> e : all.entrySet()) {
            CRC32C c = new CRC32C();
            c.update(e.getValue(), 0, e.getValue().length);
            out.putLong(e.getKey().sums).putInt(e.getKey().length).putInt((int) c.getValue()).putInt(e.getValue().length).put(e.getValue());
        }
        try {
            Files.createDirectories(p.getParent());
            try (FileChannel f = FileChannel.open(part, StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
                out.flip();
                while (out.hasRemaining()) f.write(out);
                f.force(true);
            }
            Files.move(part, p, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            Log.info("The shaders of this start could not be kept: " + e);
        }
    }
}
