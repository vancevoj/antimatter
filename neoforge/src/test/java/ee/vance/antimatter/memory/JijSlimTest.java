package ee.vance.antimatter.memory;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/** A jar inside a jar, opened the way FML opens it: the inner zip filesystem keeps the whole inner jar in a heap array. */
class JijSlimTest {
    @TempDir
    Path tmp;

    private static byte[] zip(Map<String, byte[]> entries, boolean deflate) throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(bo)) {
            z.setLevel(deflate ? 6 : 0);
            for (var e : entries.entrySet()) {
                z.putNextEntry(new ZipEntry(e.getKey()));
                z.write(e.getValue());
                z.closeEntry();
            }
        }
        return bo.toByteArray();
    }

    private static Map<String, byte[]> readAll(FileSystem fs) throws Exception {
        Map<String, byte[]> out = new TreeMap<>();
        try (Stream<Path> s = Files.walk(fs.getPath("/"))) {
            for (Path p : (Iterable<Path>) s::iterator) {
                if (Files.isRegularFile(p)) {
                    out.put(p.toString(), Files.readAllBytes(p));
                }
            }
        }
        return out;
    }

    @Test
    void nestedJarsReadTheSameFromTheFile() throws Throwable {
        Random r = new Random(7);
        Map<String, byte[]> inner = new TreeMap<>();
        for (int i = 0; i < 200; i++) {
            byte[] b = new byte[r.nextInt(50_000)];
            r.nextBytes(b);
            inner.put("pkg/C" + i + ".class", b);
        }
        inner.put("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\n".getBytes());
        byte[] innerJar = zip(inner, true);
        Path outer = tmp.resolve("outer.jar");
        Files.write(outer, zip(Map.of("META-INF/jarjar/inner.jar", innerJar, "a.txt", "x".getBytes()), true));

        try (FileSystem outerFs = FileSystems.newFileSystem(outer)) {
            Path nested = outerFs.getPath("META-INF/jarjar/inner.jar");
            // Three filesystems over the same nested jar, like JarJar, the candidate and the final union filesystem.
            List<FileSystem> zips = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                zips.add(FileSystems.newFileSystem(nested));
            }
            for (FileSystem z : zips) {
                assertEquals("jdk.nio.zipfs.ByteArrayChannel", Internals.get(z, "ch").getClass().getName());
            }
            Map<String, byte[]> before = readAll(zips.get(0));

            // Readers hammer the filesystems while they are swapped.
            AtomicInteger errors = new AtomicInteger();
            List<Thread> readers = new ArrayList<>();
            for (int t = 0; t < 6; t++) {
                FileSystem z = zips.get(t % 3);
                Thread th = new Thread(() -> {
                    try {
                        for (int k = 0; k < 20; k++) {
                            for (var e : before.entrySet()) {
                                if (!java.util.Arrays.equals(e.getValue(), Files.readAllBytes(z.getPath(e.getKey())))) {
                                    errors.incrementAndGet();
                                }
                            }
                        }
                    } catch (Exception ex) {
                        errors.incrementAndGet();
                        ex.printStackTrace();
                    }
                });
                th.start();
                readers.add(th);
            }
            int[] res = JijSlim.slim(zips, List.of(), tmp.resolve("jij"), true);
            for (Thread th : readers) {
                th.join();
            }
            assertNotNull(res);
            assertEquals(0, errors.get(), "concurrent reads during the swap");
            assertEquals(3 * before.size(), res[1], "every entry of every filesystem verified");
            for (FileSystem z : zips) {
                Object ch = Internals.get(z, "ch");
                assertInstanceOf(FileSliceChannel.class, ch);
                readAllEq(before, z);
            }
            // One file on disk for the three, one shared central directory.
            try (Stream<Path> files = Files.list(tmp.resolve("jij"))) {
                assertEquals(1, files.count());
            }
            assertTrue(JijSlim.shareDirectories(zips) > 0);
            assertSame(Internals.get(zips.get(0), "cen"), Internals.get(zips.get(2), "cen"));
            readAllEq(before, zips.get(2));
            // Closing one filesystem leaves the others readable (shared backing file).
            zips.get(0).close();
            assertEquals(before.keySet(), readAll(zips.get(1)).keySet());
            zips.get(1).close();
            zips.get(2).close();
        }
    }

    private static Map<String, byte[]> readAllEq(Map<String, byte[]> expected, FileSystem z) throws Exception {
        Map<String, byte[]> got = readAll(z);
        assertEquals(expected.keySet(), got.keySet());
        for (var e : expected.entrySet()) {
            assertArrayEquals(e.getValue(), got.get(e.getKey()), e.getKey());
        }
        return expected;
    }

    @Test
    void channelMatchesArrayChannelSemantics() throws Exception {
        byte[] data = new byte[100_000];
        new Random(1).nextBytes(data);
        Path f = tmp.resolve("d.bin");
        Files.write(f, data);
        FileSliceChannel.Backing b = new FileSliceChannel.Backing(f);
        try (FileSliceChannel ch = new FileSliceChannel(b)) {
            assertEquals(data.length, ch.size());
            ByteBuffer bb = ByteBuffer.allocate(1000);
            assertEquals(1000, ch.read(bb, 500));
            assertArrayEquals(java.util.Arrays.copyOfRange(data, 500, 1500), bb.array());
            // stateful API, per thread
            ch.position(99_990);
            bb.clear();
            assertEquals(10, ch.read(bb));
            assertEquals(100_000, ch.position());
            bb.clear();
            assertEquals(-1, ch.read(bb));
            assertEquals(-1, ch.read(ByteBuffer.allocate(4), 100_000));
            assertThrows(java.nio.channels.NonWritableChannelException.class, () -> ch.write(ByteBuffer.allocate(1)));
            // a direct buffer fills completely too
            ByteBuffer d = ByteBuffer.allocateDirect(70_000);
            assertEquals(70_000, ch.read(d, 0));
        }
        assertFalse(b.file.isOpen(), "last user closes the file");
        // interrupts do not close the shared file
        FileSliceChannel.Backing b2 = new FileSliceChannel.Backing(f);
        FileSliceChannel c2 = new FileSliceChannel(b2);
        Thread.currentThread().interrupt();
        assertEquals(10, c2.read(ByteBuffer.allocate(10), 0));
        assertTrue(Thread.interrupted());
        assertTrue(b2.file.isOpen());
        c2.close();
        assertTrue(FileChannel.class.isAssignableFrom(FileSliceChannel.class));
        assertTrue(SeekableByteChannel.class.isAssignableFrom(FileSliceChannel.class));
    }
}
