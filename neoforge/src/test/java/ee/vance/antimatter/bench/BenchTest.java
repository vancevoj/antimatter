package ee.vance.antimatter.bench;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ee.vance.antimatter.early.GlowBench;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The benchmark without a game: its numbers, its folder, its picture and what it sends. */
class BenchTest {
    private static final long MS = 1_000_000L, SECOND = 1000 * MS;

    @Test
    void averagesAndLows() {
        var s = new Samples(10 * SECOND);
        for (int i = 0; i < 990; i++) s.add(5 * MS);
        for (int i = 0; i < 10; i++) s.add(50 * MS);
        assertEquals(1000, s.frames());
        assertEquals(1000 / 5.45, s.average(), 1e-6);
        assertEquals(20, s.low(100), 1e-6);
        assertEquals(20, s.low(1000), 1e-6);
        assertEquals(50 * MS, s.longest());
        s.add(400 * MS); // longer than the table
        assertEquals(2.5, s.low(2000), 1e-6);
        assertEquals(10, s.values().get("over33") instanceof Integer n ? n - 1 : -1);
        s.add(0);
        assertEquals(1001, s.frames());
    }

    @Test
    void aRestlessComputerIsNoticed() {
        assertFalse(Bench.differ(100, 80));
        assertTrue(Bench.differ(100, 70));
        assertTrue(Bench.differ(660, 2500));
    }

    @Test
    void twoLapsMakeOneLine() {
        var a = new Samples(SECOND);
        var b = new Samples(SECOND);
        var both = new Samples(2 * SECOND);
        for (int i = 0; i < 100; i++) a.add(10 * MS);
        for (int i = 0; i < 50; i++) b.add(20 * MS);
        both.append(a);
        both.append(b);
        assertEquals(150, both.frames());
        assertEquals(75, both.average(), 1e-6);
        assertEquals(50, both.low(100), 1e-6);
        float[] g = both.usual();
        assertEquals(10, g[10], .01f);
        assertEquals(20, g[Samples.SLOTS - 10], .01f);
        for (float v : Arrays.copyOf(g, Samples.SLOTS / 2)) assertTrue(v == 0 || Math.abs(v - 10) < .01f);
    }

    @Test
    void theSiteTakesThePlan() {
        for (boolean shaders : new boolean[]{false, true}) {
            var plan = Bench.plan(shaders);
            var laps = plan.stream().filter(t -> t.phase() != null && !t.pack()).toList();
            assertEquals(List.of("automatic", "repeat"), laps.stream().map(Bench.Test::phase).toList());
            // at least twenty seconds of flight, none of it shorter than five
            assertTrue(laps.stream().mapToInt(Bench.Test::seconds).sum() >= 20 && laps.stream().allMatch(t -> t.seconds() >= 5 && t.seconds() <= 120));
            assertEquals(shaders ? 1 : 0, plan.stream().filter(t -> t.pack() && "shader-default".equals(t.phase())).count());
            assertTrue(plan.stream().noneMatch(t -> t.pack() && !shaders));
            // every pack starts with a stretch nobody measures
            assertNull(plan.getFirst().row());
            assertNull(plan.stream().filter(Bench.Test::pack).findFirst().map(Bench.Test::row).orElse(null));
            assertTrue(Bench.minutes(shaders) >= 2 && Bench.minutes(shaders) <= 5);
            assertEquals(Bench.about(shaders).size(), plan.stream().filter(t -> t.row() != null).map(t -> t.row() + t.pack()).distinct().count());
        }
    }

    @Test
    void theFlightIsTheOldOne() {
        assertArrayEquals(new double[]{-39.5, 130, .5, 90, 20}, Stage.FLIGHT.eye(0), 1e-9);
        assertArrayEquals(new double[]{-189.5, 130, .5, 90, 20}, Stage.FLIGHT.eye(15), 1e-9);
        assertArrayEquals(new double[]{-39.5, 130, .5, 90, 20}, Stage.FLIGHT.eye(30), 1e-9);
        assertEquals(256, Stage.CROWD.build().stream().filter(c -> c.startsWith("summon ")).count());
        for (Stage s : Stage.values()) for (String c : s.build()) assertFalse(c.contains(","), c); // a comma: the numbers of another language
    }

    @Test
    void onlyItsOwnWorldIsDeleted(@TempDir Path saves) throws Exception {
        var w = TrialWorld.make(saves);
        Files.createDirectories(saves.resolve(w.id).resolve("region"));
        Files.writeString(saves.resolve(w.id).resolve("region/r.0.0.mca"), "x");
        Files.createDirectories(saves.resolve("My World"));
        Files.writeString(saves.resolve("My World/level.dat"), "mine");
        Path outside = Files.createDirectories(saves.resolve("outside"));
        Files.writeString(outside.resolve("keep"), "x");
        Files.createSymbolicLink(saves.resolve(w.id).resolve("link"), outside);
        assertNull(TrialWorld.found(saves, "My World", w.word));
        assertNull(TrialWorld.found(saves, "../" + w.id, w.word));
        assertNull(TrialWorld.found(saves, w.id, UUID.randomUUID().toString()));
        assertNull(TrialWorld.found(saves, null, null));
        var again = TrialWorld.found(saves, w.id, w.word);
        assertNotNull(again);
        assertTrue(again.remove());
        assertFalse(Files.exists(saves.resolve(w.id)));
        assertTrue(Files.exists(outside.resolve("keep")) && Files.exists(saves.resolve("My World/level.dat")));
        assertTrue(again.remove()); // nothing there: nothing left
    }

    @Test
    void onlyTheRightPack() {
        assertFalse(Pack.right(new byte[Pack.SIZE]));
        assertFalse(Pack.right(new byte[0]));
    }

    @Test
    void whatTheSiteAnswers() {
        String claim = "ab".repeat(32);
        var ok = List.of("accepted-v1");
        var got = Upload.reply(204, ok, List.of(claim), List.of());
        assertEquals(claim, got.claim());
        assertEquals("Reply", got.toString()); // the code never gets into a log
        assertNull(Upload.reply(204, ok, List.of("nonsense"), List.of()).claim());
        assertEquals(Words.ARRIVED_CAPE, Words.about(got, false));
        assertEquals(Words.ARRIVED, Words.about(got, true)); // who has a cape hears nothing about one
        assertEquals(Words.ARRIVED, Words.about(Upload.reply(204, ok, List.of(), List.of()), false));
        assertEquals(Words.ENDED, Words.about(Upload.reply(204, ok, List.of(), List.of("ended")), false));
        assertEquals(Words.ARRIVED, Words.about(Upload.reply(204, ok, List.of(), List.of("ended")), true));
        for (int status : new int[]{200, 302, 400, 404, 413}) assertEquals(Words.REFUSED, Words.about(Upload.reply(status, ok, List.of(claim), List.of()), false));
        assertEquals(Words.REFUSED, Words.about(Upload.reply(204, List.of(), List.of(claim), List.of()), false));
        for (int status : new int[]{429, 500, 503, 522}) assertEquals(Words.UNREACHABLE, Words.about(Upload.reply(status, ok, List.of(claim), List.of()), false));
        var r = Upload.request("{}");
        assertEquals("https://vancevoj.com/v1/flights", r.uri().toString());
        assertEquals("request-v1", r.headers().firstValue("X-Antimatter-Cape").orElse(""));
    }

    @Test
    void namesOfHardwareAreClean() {
        assertEquals("AMD Ryzen 9 7900", Report.label("AMD Ryzen 9 7900"));
        assertEquals("Intel(R) Core(TM) i7-9700K CPU 3.60GHz", Report.label("Intel(R) Core(TM) i7-9700K CPU @ 3.60GHz"));
        for (String bad : new String[]{"/home/somebody/x", "C:\\Users\\somebody", "a@b.c", "", null}) assertEquals("unknown", Report.label(bad));
    }

    @Test
    void onlyLinuxNeedsAnotherProgramForThePicture() throws Exception {
        Path f = Path.of("/tmp/it's; rm -rf $HOME `x` \"y\".png");
        for (String os : new String[]{"Windows 11", "Windows 10", "Mac OS X"}) assertTrue(Clip.direct(os), os);
        assertFalse(Clip.direct("Linux"));
        for (var b : Clip.tools("wayland-0", ":0", f)) for (String part : b.command()) assertTrue(!part.contains("rm -rf") || part.equals(f.toAbsolutePath().toString()), part);
        assertEquals(List.of("wl-copy", "--type", "image/png"), Clip.tools("wayland-0", null, f).getFirst().command());
        assertTrue(Clip.tools(null, "", f).isEmpty());
        for (String file : new String[]{"Clip", "Shot"}) {
            // the class itself, so it holds in every edition: no text in it names one of these
            String source;
            try (var in = BenchTest.class.getResourceAsStream(file + ".class")) {
                source = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.ISO_8859_1).toLowerCase(java.util.Locale.ROOT);
            }
            for (String word : new String[]{"powershell", "cmd.exe", "osascript"}) assertFalse(source.contains(word), word);
        }
    }

    /** The bitmap Windows gets, read back by a reader that is not ours: with the head of a file before it. */
    @Test
    void theBitmapForWindowsIsThePicture() throws Exception {
        int[] argb = {0xFF112233, 0xFFFF0000, 0xFF00FF00, 0xFF0000FF, 0xFFFFFFFF, 0xFF000000};
        var dib = Clip.dib(new Picture.Image(3, 2, argb));
        var file = java.nio.ByteBuffer.allocate(14 + dib.remaining()).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        file.put((byte) 'B').put((byte) 'M').putInt(14 + dib.remaining()).putInt(0).putInt(54).put(dib);
        var read = ImageIO.read(new java.io.ByteArrayInputStream(file.array()));
        assertEquals(3, read.getWidth());
        for (int i = 0; i < argb.length; i++) assertEquals(argb[i], read.getRGB(i % 3, i / 3), "pixel " + i);
    }

    @Test
    void aPictureComesOut() throws Exception {
        int[] sheet = new int[128 * 128];
        for (int c = 33; c < 127; c++) for (int y = 0; y < 7; y++) for (int x = 0; x < 5; x++) sheet[(c / 16 * 8 + y) * 128 + c % 16 * 8 + x] = -1;
        var font = new Picture.Image(128, 128, sheet);
        var r = new Result();
        float[] usual = new float[Samples.SLOTS], peaks = new float[Samples.SLOTS];
        Arrays.fill(usual, 4);
        Arrays.fill(peaks, 5);
        peaks[100] = 40;
        for (int i = 0; i < 5; i++) r.rows.add(new GlowBench.Row("World Flight", i > 0, 240.4, 99.9, usual, peaks));
        for (int i = 0; i < 10; i++) r.facts.add(new String[]{"Processor", "Something Long And Fast 9000"});
        r.line = "Minecraft, Antimatter";
        byte[] png = Shot.draw(font, new Picture.Image(2, 2, new int[]{-1, -1, -1, -1}), r);
        var read = ImageIO.read(new java.io.ByteArrayInputStream(png));
        assertTrue(read.getWidth() >= 1600 && read.getHeight() >= 900, read.getWidth() + " x " + read.getHeight());
        int light = 0;
        for (int y = 0; y < read.getHeight(); y += 3) for (int x = 0; x < read.getWidth(); x += 3) if ((read.getRGB(x, y) & 255) > 200) light++;
        assertTrue(light > 500, "light " + light);
        assertEquals("1,234", GlowBench.number(1234.4));
        assertEquals("9.9", GlowBench.number(9.94));
        assertEquals("10", GlowBench.number(9.96));
        assertEquals("0", GlowBench.number(0));
    }

    @Test
    void aSmallLogoKeepsItsWhite() throws Exception {
        int[] star = new int[256 * 256];
        for (int y = 0; y < 256; y++) for (int x = 0; x < 256; x++) star[y * 256 + x] = x > 60 && x < 196 && y > 60 && y < 196 ? 0xFFFAFAFC : 0xFF060607;
        var c = new Picture(200, 200, 3, new Picture.Image(128, 128, new int[128 * 128]));
        c.image(new Picture.Image(256, 256, star), 10, 10, 26);
        var read = ImageIO.read(new java.io.ByteArrayInputStream(c.png()));
        assertEquals(0xFAFAFC, read.getRGB(69, 69) & 0xFFFFFF);
        assertEquals(0x060607, read.getRGB(33, 33) & 0xFFFFFF);
        assertEquals(0, read.getRGB(20, 69) & 0xFFFFFF);
    }
}
