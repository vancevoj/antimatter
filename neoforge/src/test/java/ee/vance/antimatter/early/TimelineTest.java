package ee.vance.antimatter.early;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The bar's timeline: weighted by last launch's marks, never past the next mark, never backwards, 1 at the end. */
class TimelineTest {
    @Test
    void weightsAndCaps(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("timeline.txt"), "early.window 2.0\nclient.window 10.0\ntitle 20.0\nloaded.full 40.0\n");
        Timeline.load(dir);
        assertTrue(Timeline.known());
        // Before any mark: time since JVM start against the first phase.
        assertEquals(1.0 / 40.0, Timeline.fraction(1.0), 1e-6);
        Timeline.mark("early.window", 2.5);
        // Halfway through the next phase (8 s long) at 4 s after the mark.
        assertEquals((2.0 + 4.0) / 40.0, Timeline.fraction(6.5), 1e-6);
        // Far over time: stays below the next mark (client.window at 10 of 40).
        float late = Timeline.fraction(100.0);
        assertTrue(late < 10.0f / 40.0f && late > 9.0f / 40.0f, "capped below the next phase: " + late);
        Timeline.mark("client.window", 12.0);
        float after = Timeline.fraction(12.0);
        assertEquals(10.0 / 40.0, after, 1e-6);
        Timeline.mark("loaded.full", 30.0);
        assertEquals(1f, Timeline.fraction(30.0));
    }
}
