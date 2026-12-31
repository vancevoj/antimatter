package ee.vance.antimatter.land;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Land that released versions have written (src/test/resources/land, a folder for each): to this version, back to those and here again. */
class LandOldFilesTest {
    /** Everything on one hill of trees. */
    private static final long TREE = LandColumn.of(LandColumn.TREE, 90, 80, 0x123456, 0, false);
    private static final LandStore.Maker FOREST = (key, c) -> {
        for (int i = 0; i < c.length; i++) if (c[i] == 0) c[i] = TREE;
    };

    private static List<Path> versions() throws IOException {
        try (var all = Files.list(Path.of("src/test/resources/land"))) {
            List<Path> out = all.filter(Files::isDirectory).sorted().toList();
            assertTrue(out.size() >= 2);
            return out;
        }
    }

    private static Path copy(Path from, Path to) throws IOException {
        try (var all = Files.walk(from)) {
            for (Path p : (Iterable<Path>) all::iterator) {
                Path t = to.resolve(from.getFileName().toString()).resolve(from.relativize(p).toString().replace(File.separatorChar, '/'));
                if (Files.isDirectory(p)) Files.createDirectories(t);
                else Files.copy(p, t);
            }
        }
        return to.resolve(from.getFileName().toString());
    }

    private static List<Path> files(Path folder) throws IOException {
        try (var all = Files.walk(folder)) {
            return all.filter(p -> p.toString().endsWith(".land")).sorted().toList();
        }
    }

    /** Files of 0.5.15 to 0.5.20 have marks with another number: what those versions computed is painted again, what was seen is not. */
    @Test
    void landWithAnotherNumberIsPaintedAgain(@TempDir Path folder) throws IOException {
        long key = LandKey.of(0, 1, 2), seen = LandColumn.markSeen(TREE);
        long[] c = new long[LandKey.COLUMNS];
        Arrays.fill(c, TREE);
        c[7] = seen;
        LandFiles files = new LandFiles(folder, true);
        files.write(key, c);
        files.save();
        assertArrayEquals(c, new LandFiles(folder, true).read(key), "this version's own land stays as it is");
        Path file = files(folder).getFirst();
        byte[] all = Files.readAllBytes(file);
        assertEquals(0x414D5034, java.nio.ByteBuffer.wrap(all).getInt(all.length - 36));
        all[all.length - 33] = 0x31;
        Files.write(file, all);
        long[] old = new LandFiles(folder, true).read(key);
        for (int i = 0; i < old.length; i++) assertEquals(i == 7 ? seen : LandColumn.markGuessed(TREE), old[i]);
    }

    /** Reads a file as versions 0.5.6 to 0.5.14 do: 256 pieces, and what stands behind them is not looked at. */
    private static Map<Long, long[]> oldRead(Path file) throws IOException {
        Map<Long, long[]> out = new TreeMap<>();
        String[] name = file.getFileName().toString().split("\\.");
        int level = Integer.parseInt(file.getParent().getFileName().toString()), x = Integer.parseInt(name[0]), z = Integer.parseInt(name[1]);
        try (DataInputStream in = new DataInputStream(Files.newInputStream(file))) {
            assertEquals(0x414D4C44, in.readInt());
            assertEquals(3, in.readInt());
            for (int i = 0; i < 256; i++) {
                byte[] b = new byte[in.readInt()];
                in.readFully(b);
                if (b.length > 0) out.put(LandKey.of(level, x * 16 + i % 16, z * 16 + i / 16), LandCode.unpack(b));
            }
        }
        return out;
    }

    /** And writes it as they do. */
    private static void oldWrite(Path file, Map<Long, long[]> pieces) throws IOException {
        try (DataOutputStream out = new DataOutputStream(Files.newOutputStream(file))) {
            out.writeInt(0x414D4C44);
            out.writeInt(3);
            byte[][] all = new byte[256][];
            pieces.forEach((k, c) -> all[(LandKey.z(k) & 15) * 16 + (LandKey.x(k) & 15)] = LandCode.pack(c));
            for (byte[] b : all) {
                out.writeInt(b == null ? 0 : b.length);
                if (b != null) out.write(b);
            }
        }
    }

    private static boolean land(long c) {
        return LandColumn.kind(c) == LandColumn.GROUND || LandColumn.kind(c) == LandColumn.TREE;
    }

    /** The same column. A tree has been given a shape, for which its colour has made a little room. */
    private static void assertSame(long old, long c) {
        if (LandColumn.kind(old) != LandColumn.TREE || !LandColumn.shaped(c)) {
            assertEquals(LandColumn.look(old), LandColumn.look(c));
            return;
        }
        assertEquals(LandColumn.TREE, LandColumn.kind(c));
        assertEquals(LandColumn.top(old), LandColumn.top(c));
        assertEquals(LandColumn.ground(old), LandColumn.ground(c));
        assertEquals(LandColumn.light(old), LandColumn.light(c));
        assertEquals(LandColumn.capped(old), LandColumn.capped(c));
        for (int s = 0; s < 24; s += 8) assertEquals(LandColumn.rgb(old) >> s & 255, LandColumn.rgb(c) >> s & 255, 4);
    }

    /** What this version makes of a file without marks: what was seen and water as they were, all other land marked. */
    private static void assertUnmarked(Map<Long, long[]> was, LandFiles files) {
        was.forEach((key, old) -> {
            long[] c = files.read(key);
            for (int i = 0; i < c.length; i++) {
                assertEquals(land(old[i]) && !LandColumn.seen(old[i]), LandColumn.guessed(c[i]));
                assertEquals(LandColumn.look(old[i]), LandColumn.look(c[i]));
                assertEquals(LandColumn.seen(old[i]), LandColumn.seen(c[i]));
            }
        });
    }

    @Test
    void thereAndBackAndThereAgain(@TempDir Path temp) throws Exception {
        for (Path version : versions()) {
            Path folder = copy(version, temp);
            int seen = 0, computed = 0;
            for (Path file : files(folder)) {
                Map<Long, long[]> was = oldRead(file);
                assertFalse(was.isEmpty());
                assertUnmarked(was, new LandFiles(folder, true));
                // On a server nothing can be computed again, so nothing is marked.
                LandFiles server = new LandFiles(folder, false);
                was.forEach((key, old) -> assertArrayEquals(old, server.read(key)));

                // The land shows as it was first, then it is painted again.
                LandStore store = new LandStore(new LandFiles(folder, true), 512);
                Set<Long> changed = new HashSet<>();
                for (Map.Entry<Long, long[]> e : was.entrySet()) {
                    long[] c = store.columns(e.getKey(), FOREST), old = e.getValue();
                    for (int i = 0; i < c.length; i++) if (old[i] != 0) {
                        assertSame(old[i], c[i]);
                        assertEquals(LandColumn.kind(c[i]) == LandColumn.TREE, LandColumn.shaped(c[i]));
                    }
                }
                for (long key : store.guessed(was::containsKey)) store.paint(key, FOREST, changed::add);
                assertTrue(store.guessed(was::containsKey).isEmpty(), "once is enough");
                store.save();

                // An older version reads all of it.
                Map<Long, long[]> back = oldRead(file);
                for (Map.Entry<Long, long[]> e : was.entrySet()) {
                    long[] old = e.getValue(), c = back.getOrDefault(e.getKey(), old);
                    for (int i = 0; i < c.length; i++) {
                        if (LandColumn.seen(old[i])) {
                            assertSame(old[i], c[i]); // what the player has seen is never painted over
                            assertTrue(LandColumn.seen(c[i]));
                            seen++;
                        } else if (land(old[i])) {
                            assertEquals(TREE, c[i]);
                            computed++;
                        } else if (old[i] != 0) assertEquals(old[i], c[i]);
                    }
                }
                // It writes something of its own without marks, and that counts as painted by it again.
                oldWrite(file, was);
                assertUnmarked(was, new LandFiles(folder, true));
            }
            assertTrue(seen > 1000 && computed > 1000, version + ": " + seen + " seen, " + computed + " computed");
        }
    }

    @Test
    void marksLastAndGuessesAreRepeatedOnlyForNews(@TempDir Path folder) {
        long key = LandKey.of(2, 5, -9), bare = LandColumn.markGuessed(LandColumn.of(LandColumn.GROUND, 80, 80, 0x707070, 0, false));
        LandStore.Maker guess = (k, c) -> {
            for (int i = 0; i < c.length; i++) if (c[i] == 0) c[i] = i % 2 == 0 ? bare : TREE;
        };
        LandStore s = new LandStore(new LandFiles(folder, true), 64);
        s.columns(key, guess);
        assertTrue(s.guessed(k -> true).isEmpty(), "painted just now with all that is known");
        s.learned();
        assertEquals(List.of(key), s.guessed(k -> true));
        s.paint(key, guess, k -> {
            throw new AssertionError("nothing looks different");
        });
        assertTrue(s.guessed(k -> true).isEmpty());
        s.save();
        // The next session tries once: the biome may have been seen while nobody looked at this piece.
        LandStore again = new LandStore(new LandFiles(folder, true), 64);
        long[] c = again.columns(key, FOREST);
        assertTrue(LandColumn.guessed(c[0]) && !LandColumn.guessed(c[1]));
        assertEquals(List.of(key), again.guessed(k -> true));
        Set<Long> changed = new HashSet<>();
        again.paint(key, FOREST, changed::add);
        assertEquals(5, changed.size(), "the piece and its four neighbours");
        assertEquals(TREE, again.columns(key, FOREST)[0]);
        assertTrue(again.guessed(k -> true).isEmpty());
        // A generator that cannot be asked takes nothing away.
        LandStore silent = new LandStore(new LandFiles(folder, true), 64);
        long[] before = silent.columns(key, FOREST).clone();
        silent.paint(key, (k, columns) -> {
        }, changed::add);
        assertArrayEquals(before, silent.columns(key, FOREST));
        again.guessed(k -> false);
        assertTrue(again.guessed(k -> true).isEmpty());
    }

    @Test
    void anInterruptedWriteLeavesTheOldFile(@TempDir Path temp) throws Exception {
        Path folder = copy(versions().getFirst(), temp), file = files(folder).getLast();
        byte[] whole = Files.readAllBytes(file);
        Map<Long, long[]> was = oldRead(file);
        // Ended while the new file was written: it lies beside the old one and is not looked at.
        Files.write(file.resolveSibling(file.getFileName() + ".new"), Arrays.copyOf(whole, whole.length / 2));
        assertUnmarked(was, new LandFiles(folder, true));
        LandStore store = new LandStore(new LandFiles(folder, true), 512);
        for (long key : was.keySet()) store.columns(key, FOREST);
        for (long key : store.guessed(k -> true)) store.paint(key, FOREST, k -> {
        });
        store.save();
        byte[] marked = Files.readAllBytes(file);
        assertTrue(marked.length > 36);
        // Cut anywhere in the marks: the pieces in front of them are whole.
        Map<Long, long[]> now = oldRead(file);
        for (int cut : new int[]{1, 8, 33, 35, 36}) {
            Files.write(file, Arrays.copyOf(marked, marked.length - cut));
            assertUnmarked(now, new LandFiles(folder, true));
        }
        List<Long> keys = new ArrayList<>(now.keySet());
        Files.write(file, marked);
        for (long key : keys) for (long c : new LandFiles(folder, true).read(key)) assertFalse(LandColumn.guessed(c));
    }
}
