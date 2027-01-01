package rip.antimatter.early;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class GoalTest {
    @Test
    void theFourButtonsAreAsWideAsTheRowsBelow() {
        assertEquals(310, Goal.ALL.stream().mapToInt(Goal::width).sum() + 3 * Goal.BETWEEN);
        assertTrue(Goal.SMALL * 2 < Goal.WIDTH, "Custom is the small one");
        for (int i = 0; i < 4; i++) assertEquals(i * (Goal.WIDTH + Goal.BETWEEN), i * 160 + Goal.shift(Goal.ALL.get(i)));
        assertEquals(List.of("Performance", "Default", "Best Graphics", "Custom"), Goal.ALL.stream().map(Goal::name).toList());
        assertEquals("Your own settings.", Goal.help(Goal.CUSTOM));
    }

    @Test
    void searchFindsIt() {
        for (String s : new String[]{"fps", "graphics", "quality", "vsync", "best", "refresh rate", "custom", "default", "performance", "vanilla", "defaults for this device"}) assertTrue(Goal.matches(s), s);
        assertFalse(Goal.matches(""));
        assertFalse(Goal.matches("leaves"));
    }

    /** Neither Default nor Best Graphics enlarges a smaller picture or shows one a second time, on any computer, with a shader pack or without. */
    @Test
    void onlyPerformanceSavesOnThePicture() {
        var plain = Goal.plain();
        assertEquals("off", plain.get("render.scale"));
        assertEquals("off", plain.get("shaders.fastRendering"));
        assertEquals("off", plain.get("shaders.shadowQuality"), "off: the shadows of the pack itself");
        assertEquals("false", plain.get("shaders.shadowReuse"));
        assertEquals("false", plain.get("terrain.surface"));
        for (var row : new DeviceTable[]{DeviceTable.IGPU_LOW_TABLE, DeviceTable.IGPU_MID_TABLE, DeviceTable.DISCRETE_LOW_TABLE, DeviceTable.DISCRETE_TABLE, DeviceTable.DISCRETE_HIGH_TABLE, null}) {
            for (boolean modern : new boolean[]{false, true}) for (String pack : new String[]{null, "", "Antimatter Cinema"}) {
                Ladder l = new Ladder(row, modern, pack != null, false, 4L << 30, pack == null || pack.isEmpty() ? null : pack);
                plain.forEach((k, v) -> {
                    if (!k.equals("render.scale")) assertEquals(v, l.fixed.get(k), k);
                });
                assertTrue(l.knobs.stream().noneMatch(k -> plain.containsKey(k.key()) && !k.size()));
                var size = l.knobs.stream().filter(Ladder.Knob::size).findFirst().orElseThrow();
                assertTrue(size.live());
                assertEquals("off", size.values()[l.plan(new double[]{1, 1}, 4, null, null)[l.knobs.indexOf(size)]], "room enough: every pixel");
                var leaves = l.knobs.stream().filter(k -> k.key().equals("terrain.leafCull")).findFirst().orElseThrow();
                assertArrayEquals(new String[]{"true", "false"}, leaves.values(), "every leaf is the better picture, leaving some out the way back");
                int at = l.knobs.indexOf(leaves);
                assertEquals(1, l.plan(new double[]{1, 1}, 4, null, null)[at], "room enough: every leaf");
                assertEquals(0, l.plan(new double[]{1, 1}, .9, null, null)[at], "no room");
            }
        }
    }

    /** A locked setting has one value, whatever it is, and a price near the truth. All others are planned around it. */
    @Test
    void whatIsLockedStaysAndTheRestIsPlannedAroundIt() {
        for (boolean modern : new boolean[]{false, true}) for (boolean land : new boolean[]{false, true}) {
            java.util.function.Supplier<Ladder> fresh = () -> new Ladder(DeviceTable.DISCRETE_TABLE, modern, true, land, 8L << 30, "Antimatter Cinema");
            Ladder free = fresh.get(), held = fresh.get().keep(Map.of("renderDistance", "32", "render.scale", "50", "mipmapLevels", "0", "maxFps", "120", Goal.PACK + "Antimatter Cinema", "high", "gone", "1"));
            assertEquals(free.keys(), held.keys(), "the same settings in the same order");
            assertEquals("0", held.fixed.get("mipmapLevels"));
            assertEquals("120", held.fixed.get("maxFps"));
            assertFalse(held.fixed.containsKey("gone"));
            for (double budget : new double[]{.1, 4, 400}) for (int[] at : new int[][]{held.plan(new double[]{1, 1}, budget, null, null), held.first(new double[]{1, 1}, budget)}) {
                var v = held.values(at);
                assertEquals("32", v.get("renderDistance"));
                assertEquals("50", v.get("render.scale"));
                assertEquals("high", v.get(Goal.PACK + "Antimatter Cinema"));
            }
            double near = held.knobs.getFirst().gpu()[0], most = free.knobs.getFirst().gpu()[free.knobs.getFirst().gpu().length - 1];
            assertTrue(near >= most, "32 chunks cost no less than the most this preset would choose: " + near + ", " + most);
            assertEquals(1 - .8 * .75, held.size(held.first(new double[]{1, 1}, 4)), 1e-9, "a quarter of the pixels");
            var dear = held.values(held.plan(new double[]{1, 1}, 3, null, null));
            var cheap = free.keep(Map.of("renderDistance", "8")).values(free.plan(new double[]{1, 1}, 3, null, null));
            if (!land) assertTrue(Double.parseDouble(dear.get("entityDistanceScaling")) <= Double.parseDouble(cheap.get("entityDistanceScaling")));
        }
        assertEquals(1, fixedScale("auto"), "Auto is not known here");
    }

    private static double fixedScale(String value) {
        Ladder l = new Ladder(DeviceTable.DISCRETE_TABLE, false, false, false, 8L << 30).keep(Map.of("render.scale", value));
        return l.size(new int[l.knobs.size()]);
    }

    /** Minecraft's own values on every computer, except where they do not fit into the memory. */
    @Test
    void defaultLooksLikeMinecraft() {
        long gb = 1L << 30;
        for (var row : new DeviceTable[]{DeviceTable.IGPU_LOW_TABLE, DeviceTable.IGPU_MID_TABLE, DeviceTable.DISCRETE_LOW_TABLE, DeviceTable.DISCRETE_TABLE, DeviceTable.DISCRETE_HIGH_TABLE}) {
            DeviceTable t = DeviceTable.plain(row, 16 * gb, 4 * gb);
            assertEquals(new DeviceTable(row.tier(), 12, row.simulationDistance(), DeviceTable.FANCY, DeviceTable.CLOUDS_FANCY, DeviceTable.PARTICLES_ALL, 100, 4, 2), t);
            assertEquals(8, DeviceTable.plain(row, 16 * gb, gb).renderDistance());
            assertEquals(10, DeviceTable.plain(row, 8 * gb, 4 * gb).renderDistance());
        }
        assertNull(DeviceTable.plain(null, 16 * gb, 4 * gb));
    }

    @Test
    void valuesGoToTextAndBack() {
        Map<String, String> v = new LinkedHashMap<>();
        v.put("renderDistance", "16");
        v.put("shaders.fastRendering", "off");
        v.put("entityDistanceScaling", "1.25");
        assertEquals(v, Goal.values(Goal.text(v)));
        assertTrue(Goal.values("").isEmpty());
        assertTrue(Goal.values(";;x;=3").isEmpty(), "a file somebody has written in by hand");
    }
}
