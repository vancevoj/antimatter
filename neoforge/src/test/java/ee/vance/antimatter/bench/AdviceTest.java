package ee.vance.antimatter.bench;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AdviceTest {
    private static Map<String, Object> test(String name, double fps, double gcMs, double graphics, Object... mods) {
        return Map.of("name", name, "fps", fps, "wallSeconds", 10d, "gcMs", gcMs, "graphicsBound", graphics, "modTime", List.of(mods));
    }

    private static Map<String, Object> mod(String id, double share) {
        return Map.of("id", id, "share", share);
    }

    private static String say(Map<String, Object>... tests) {
        return Advice.of(List.of(tests), 4, 16, 24, id -> id.equals("slowmod") ? "Slow Mod" : id);
    }

    @Test
    void aFastGameGetsNone() {
        assertNull(say(test("World Flight", 200, 5000, 1, mod("slowmod", .9))));
        assertNull(Advice.of(List.of(), 4, 16, 24, id -> id));
    }

    @Test
    void theModOfTheSlowestTestIsNamed() {
        String s = say(test("World Flight", 90, 10, 0, mod("other", .5)), test("Crowd", 11, 10, .9, mod("antimatter", .6), mod("slowmod", .3)));
        assertTrue(s.startsWith("Slow Mod takes 30 % of the time in the slowest test (Crowd)."), s);
    }

    @Test
    void memoryComesFirstAndOnlyAsMuchAsThereIs() {
        assertTrue(say(test("Crowd", 20, 2000, 0, mod("slowmod", .5))).endsWith("Allow it 6 GB in your launcher."));
        assertFalse(Advice.of(List.of(test("Crowd", 20, 2000, 0)), 4, 8, 24, id -> id).contains("Allow it"));
    }

    @Test
    void theGraphicsCardGetsALowerDistance() {
        assertTrue(say(test("World Flight", 30, 10, .95, mod("antimatter", .4))).contains("12 instead of 24"));
        assertTrue(Advice.of(List.of(test("World Flight", 30, 10, .95)), 4, 16, 8, id -> id).contains("Render Scale"));
        assertNull(say(test("World Flight", 30, 10, .1)));
    }

    @Test
    void stutterIsExplainedByWhatMostLongFramesHadInCommon() {
        for (String[] c : new String[][]{{"longCollector", "Allow it 6 GB"}, {"longAtScreen", "graphics driver"}, {"longWaiting", "other programs use the processor"}, {"longGraphics", "Render Distance"}}) {
            var t = new java.util.HashMap<>(test("Crowd", 300, 10, .1));
            t.put("low1", 18d);
            t.put("longFrames", 20);
            t.put(c[0], 15);
            if (c[0].equals("longAtScreen")) t.put("longWaiting", 16);
            String s = say(test("World Flight", 400, 10, .1), t);
            assertTrue(s != null && s.contains(c[1]), c[0] + ": " + s);
            t.put("low1", 90d);
            assertNull(say(t));
        }
    }

    @Test
    void sharesAreOfAllLooksAndOnlyAfterEnoughOfThem() {
        var t = new ModTime();
        for (int i = 0; i < 39; i++) t.look("a");
        assertTrue(t.values().isEmpty());
        for (int i = 0; i < 61; i++) t.look(i < 21 ? "b" : i < 22 ? "c" : null);
        assertEquals(List.of(mod("a", .39), mod("b", .21)), t.values());
        t.end();
        t.look("b");
        assertEquals(.39, t.values().get(0).get("share"));
    }
}
