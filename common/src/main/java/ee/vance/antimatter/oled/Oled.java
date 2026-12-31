package ee.vance.antimatter.oled;

import java.util.ArrayList;
import java.util.List;

/** The OLED parts' counters for {@code /antimatter oled} and the F3 line. */
public final class Oled {
    private Oled() {
    }

    public static List<String> lines() {
        List<String> out = new ArrayList<>();
        out.add(OledSky.stats());
        out.add(OledParticles.stats());
        out.add(OledEntities.stats());
        out.add(OledBlockEntities.stats());
        return out;
    }
}
