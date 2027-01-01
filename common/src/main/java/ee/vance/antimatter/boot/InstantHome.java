package ee.vance.antimatter.boot;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.early.Instant;
import ee.vance.antimatter.early.InstantWindow;
import java.util.List;

/** This part also runs during installation, before Minecraft classes can load. */
public final class InstantHome {
    static boolean passed;
    static int pictures;

    private InstantHome() { }

    public static float bar() {
        return passed || !InstantWindow.showing() ? -1.0f : Instant.progress();
    }

    public static void mark(String name, double seconds) {
        if (!passed && InstantWindow.showing()) InstantWindow.progress((float)(.65 * seconds / (seconds + 4)));
    }

    public static List<String> report() {
        return Feature.BOOT_INSTANT.on() && pictures != 0 ? List.of("Instant home: " + pictures + " early pictures") : List.of();
    }
}
