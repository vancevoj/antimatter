package ee.vance.antimatter.early;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.*;

class PresetsTest {
    /** The settings of a game, and what the presets make of them there. */
    private static final class Game {
        final Map<String, String> now = new TreeMap<>(Map.of("renderDistance", "9", "particles", "MINIMAL", "maxFps", "120", "gamma", "0.5", "terrain.distantLand", "true"));
        Presets p = new Presets(Goal.NONE, "", "");

        void click(String goal) {
            if (goal.equals(Goal.CUSTOM)) {
                now.putAll(p.custom(false));
                return;
            }
            Map<String, String> kept = new TreeMap<>(now);
            kept.remove("terrain.distantLand"); // no preset has anything to do with it
            p.leave(kept, false);
            Map<String, String> set = goal.equals(Goal.FPS) ? Map.of("renderDistance", "10", "particles", "ALL", "maxFps", "260") : goal.equals(Goal.DEFAULT) ? Map.of("renderDistance", "12", "particles", "ALL", "maxFps", "260") : Map.of("renderDistance", "20", "particles", "ALL", "maxFps", "260");
            now.putAll(set);
            p.took(goal, set);
        }

        void restart() {
            p = new Presets(p.goal(), p.values(), p.own());
            p.start(now);
        }
    }

    @Test
    void aChangeOfThePlayerMakesItCustomAndNothingElseMoves() {
        for (String goal : new String[]{Goal.FPS, Goal.DEFAULT, Goal.GRAPHICS}) {
            Game g = new Game();
            g.click(goal);
            assertNull(g.p.changed(g.now));
            assertEquals(goal, g.p.lit(false));
            g.now.put("particles", "DECREASED");
            Map<String, String> before = new TreeMap<>(g.now);
            assertEquals("particles", g.p.changed(g.now));
            assertEquals(Goal.CUSTOM, g.p.lit(true));
            assertNull(g.p.changed(g.now), "said once");
            g.p.adjusted("renderDistance", "32");
            assertEquals("", g.p.values(), "the controller has nothing to say any more");
            assertEquals(before, g.now);
            g.click(Goal.CUSTOM);
            assertEquals(before, g.now, "it is lit already");
        }
    }

    @Test
    void distantLandIsAMatterOfItsOwn() {
        for (String on : new String[]{"true", "false"}) {
            Game g = new Game();
            for (String goal : new String[]{Goal.FPS, Goal.GRAPHICS, Goal.CUSTOM, Goal.DEFAULT, Goal.GRAPHICS, Goal.FPS, Goal.DEFAULT, Goal.CUSTOM}) {
                g.now.put("terrain.distantLand", on);
                g.click(goal);
                assertEquals(on, g.now.get("terrain.distantLand"), goal);
                assertNull(g.p.changed(g.now));
            }
        }
        for (String key : Goal.OWNED) assertFalse(key.startsWith("land.") || key.equals("terrain.distantLand"), key);
        for (String goal : Goal.ALL) assertFalse(Goal.help(goal).contains("Distant Land"), goal);
    }

    @Test
    void whatNoPresetOwnsChangesNothing() {
        Game g = new Game();
        g.click(Goal.GRAPHICS);
        g.now.put("gamma", "1.0");
        g.now.put("terrain.distantLand", "false");
        assertNull(g.p.changed(g.now));
        assertEquals(Goal.GRAPHICS, g.p.lit(false));
        for (String key : new String[]{"gamma", "fullscreen", "guiScale", "hud.fps", "terrain.distantLand", "land.distance"}) assertFalse(Goal.OWNED.contains(key), key);
    }

    @Test
    void bestGraphicsAdjustsItselfWithoutBecomingCustom() {
        Game g = new Game();
        g.click(Goal.GRAPHICS);
        for (String distance : new String[]{"18", "16", "20"}) {
            g.now.put("renderDistance", distance);
            g.p.adjusted("renderDistance", distance);
            assertNull(g.p.changed(g.now));
        }
        // The game ended before both files were written: what is there at the start counts.
        g.now.put("renderDistance", "14");
        g.restart();
        assertNull(g.p.changed(g.now));
        assertEquals(Goal.GRAPHICS, g.p.lit(false));
    }

    @Test
    void customBringsBackTheOwnSettings() {
        Game g = new Game();
        Map<String, String> mine = new TreeMap<>(g.now);
        assertEquals(Goal.CUSTOM, g.p.lit(false), "own settings from an older version");
        g.click(Goal.FPS);
        assertNotEquals(mine, g.now);
        g.restart();
        g.click(Goal.GRAPHICS);
        g.click(Goal.CUSTOM);
        assertEquals(mine, g.now, "from before the first preset");
        assertEquals(Goal.CUSTOM, g.p.lit(true));
        // The last own settings count: changed on top of a preset, then a preset again.
        g.click(Goal.FPS);
        g.now.put("maxFps", "144");
        assertNotNull(g.p.changed(g.now));
        mine = new TreeMap<>(g.now);
        g.click(Goal.GRAPHICS);
        g.click(Goal.CUSTOM);
        assertEquals(mine, g.now);
    }

    @Test
    void aNewPlayerStartsWithDefault() {
        Presets p = new Presets(Goal.NONE, "", "");
        assertEquals(Goal.DEFAULT, p.lit(true));
        p.took(Goal.DEFAULT, Map.of("renderDistance", "12"));
        assertEquals(Goal.DEFAULT, p.lit(true));
        assertTrue(p.custom(true).isEmpty(), "there never were any own settings");
        assertEquals(Goal.CUSTOM, p.lit(true), "a click counts even when nothing changes");
    }
}
