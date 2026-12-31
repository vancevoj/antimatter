package ee.vance.antimatter.install;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;
import java.util.zip.*;

/**
 * Minecraft's jar while it is patched. A class is unpacked when somebody asks for it; what nobody changed (nine of ten
 * classes and every picture) goes into the new jar exactly as it is packed in the old one.
 */
final class Packed implements AutoCloseable {
    private record Entry(FileChannel in, long header, int name, int packed, int size, int crc, int method) {
        /** The entry's bytes as they are in the file. */
        ByteBuffer raw() throws IOException {
            ByteBuffer b = read(in, header, (int) Math.min(30L + name + packed + 256, in.size() - header));
            int from = 30 + name + Short.toUnsignedInt(b.getShort(28));
            if (from + packed > b.limit()) { b = read(in, header + from, packed); from = 0; }
            return b.slice(from, packed);
        }

        byte[] bytes() throws IOException {
            ByteBuffer raw = raw();
            byte[] out = new byte[size];
            if (method == 0) { raw.get(out); return out; }
            Inflater i = new Inflater(true);
            try {
                i.setInput(raw);
                int n = 0;
                while (n < size) {
                    int k = i.inflate(out, n, size - n);
                    if (k == 0) break;
                    n += k;
                }
                CRC32 c = new CRC32();
                c.update(out);
                if (n != size || (int) c.getValue() != crc) throw new IOException("damaged jar");
                return out;
            } catch (DataFormatException e) {
                throw new IOException("damaged jar", e);
            } finally {
                i.end();
            }
        }
    }

    private final List<FileChannel> open = new ArrayList<>();
    private final Map<String, Entry> packed = new HashMap<>(16384), files = new LinkedHashMap<>(32768);
    private final Map<String, byte[]> changed = new HashMap<>(1024);
    private Set<String> names = new LinkedHashSet<>(16384);

    Packed(List<Path> jars) throws IOException {
        for (Path p : jars) read(FileChannel.open(p));
    }

    private static ByteBuffer read(FileChannel in, long at, int n) throws IOException {
        ByteBuffer b = ByteBuffer.allocate(n).order(ByteOrder.LITTLE_ENDIAN);
        while (b.hasRemaining()) if (in.read(b, at + b.position()) < 0) throw new IOException("damaged jar");
        return b.flip();
    }

    /** Leaves out the folders and the signature, which cannot match a changed jar. */
    private void read(FileChannel in) throws IOException {
        open.add(in);
        int n = (int) Math.min(in.size(), 65557), at = n - 22;
        ByteBuffer end = read(in, in.size() - n, n);
        while (at >= 0 && end.getInt(at) != 0x06054b50) at--;
        if (at < 0) throw new IOException("not a jar");
        ByteBuffer d = read(in, Integer.toUnsignedLong(end.getInt(at + 16)), end.getInt(at + 12));
        while (d.remaining() >= 46 && d.getInt(d.position()) == 0x02014b50) {
            int p = d.position(), name = Short.toUnsignedInt(d.getShort(p + 28));
            String s = new String(d.array(), p + 46, name, StandardCharsets.UTF_8);
            Entry e = new Entry(in, Integer.toUnsignedLong(d.getInt(p + 42)), name, d.getInt(p + 20), d.getInt(p + 24), d.getInt(p + 16), d.getShort(p + 10));
            d.position(p + 46 + name + Short.toUnsignedInt(d.getShort(p + 30)) + Short.toUnsignedInt(d.getShort(p + 32)));
            if (s.endsWith("/") || s.startsWith("META-INF/") && (s.endsWith(".SF") || s.endsWith(".RSA") || s.endsWith(".MF"))) continue;
            if (!s.endsWith(".class")) files.putIfAbsent(s, e);
            else if (names.add(s = s.substring(0, s.length() - 6))) packed.put(s, e);
        }
    }

    /** The classes' internal names, in the order of the jar. */
    Set<String> names() { return names; }

    /** A class, or null when the game has none of that name. */
    byte[] get(String name) {
        byte[] b = changed.get(name);
        if (b != null) return b;
        Entry e = packed.get(name);
        try {
            return e == null ? null : e.bytes();
        } catch (IOException x) {
            throw new java.io.UncheckedIOException(x);
        }
    }

    void put(String name, byte[] b) {
        names.add(name);
        changed.put(name, b);
    }

    /** Every class unpacked, for a version whose classes all get other names. */
    Map<String, byte[]> all() {
        Map<String, byte[]> m = new LinkedHashMap<>(names.size() * 2);
        for (String n : names) m.put(n, get(n));
        return m;
    }

    void replace(Map<String, byte[]> all) {
        names = new LinkedHashSet<>(all.keySet());
        packed.clear();
        changed.clear();
        changed.putAll(all);
    }

    /** The finished jar: the classes, Minecraft's files, then those of ours that it does not have itself. */
    void write(OutputStream to, Map<String, byte[]> ours) throws IOException {
        Out out = new Out(to);
        for (String n : names) {
            byte[] b = changed.get(n);
            if (b != null) out.pack(n + ".class", b);
            else out.copy(n + ".class", packed.get(n));
        }
        for (var e : files.entrySet()) out.copy(e.getKey(), e.getValue());
        for (var e : ours.entrySet()) if (!files.containsKey(e.getKey())) out.pack(e.getKey(), e.getValue());
        out.end();
    }

    @Override public void close() throws IOException { for (FileChannel c : open) c.close(); }

    private static final class Out {
        private final OutputStream to;
        private final java.io.ByteArrayOutputStream list = new java.io.ByteArrayOutputStream(1 << 21);
        private final Deflater deflater = new Deflater(1, true);
        private byte[] room = new byte[1 << 16];
        private long at;
        private int count;

        Out(OutputStream to) { this.to = to; }

        void copy(String name, Entry e) throws IOException {
            ByteBuffer b = e.raw();
            put(name, e.method, e.crc, e.packed, e.size, b.array(), b.arrayOffset());
        }

        void pack(String name, byte[] b) throws IOException {
            CRC32 c = new CRC32();
            c.update(b);
            deflater.reset();
            deflater.setInput(b);
            deflater.finish();
            int n = 0;
            while (!deflater.finished()) {
                if (n == room.length) room = Arrays.copyOf(room, n * 2);
                n += deflater.deflate(room, n, room.length - n);
            }
            put(name, 8, (int) c.getValue(), n, b.length, room, 0);
        }

        private void put(String name, int method, int crc, int packed, int size, byte[] data, int from) throws IOException {
            byte[] n = name.getBytes(StandardCharsets.UTF_8);
            ByteBuffer h = ByteBuffer.allocate(46).order(ByteOrder.LITTLE_ENDIAN);
            // version 2.0, names in UTF-8, the same date for all (1 January 1980)
            h.putInt(0x04034b50).putShort((short) 20).putShort((short) 0x800).putShort((short) method).putShort((short) 0).putShort((short) 33).putInt(crc).putInt(packed).putInt(size).putShort((short) n.length).putShort((short) 0);
            to.write(h.array(), 0, 30);
            to.write(n);
            to.write(data, from, packed);
            h.clear();
            h.putInt(0x02014b50).putShort((short) 20).putShort((short) 20).putShort((short) 0x800).putShort((short) method).putShort((short) 0).putShort((short) 33).putInt(crc).putInt(packed).putInt(size).putShort((short) n.length)
                    .putShort((short) 0).putShort((short) 0).putShort((short) 0).putShort((short) 0).putInt(0).putInt((int) at);
            list.write(h.array(), 0, 46);
            list.write(n);
            at += 30L + n.length + packed;
            count++;
        }

        void end() throws IOException {
            deflater.end();
            if (count > 65534 || at > 0xFFFFFFF0L) throw new IOException("too many files for one jar");
            list.writeTo(to);
            to.write(ByteBuffer.allocate(22).order(ByteOrder.LITTLE_ENDIAN).putInt(0x06054b50).putInt(0).putShort((short) count).putShort((short) count).putInt(list.size()).putInt((int) at).putShort((short) 0).array());
        }
    }
}
