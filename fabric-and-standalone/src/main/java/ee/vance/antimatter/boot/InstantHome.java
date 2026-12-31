package ee.vance.antimatter.boot;

import java.util.List;

/** The early home screen covers the time a mod loader needs before Minecraft starts. This edition has no such time. */
public final class InstantHome {
    private InstantHome() { }
    public static float bar() { return -1.0F; }
    public static void mark(String name, double t) { }
    public static List<String> report() { return List.of(); }
}
