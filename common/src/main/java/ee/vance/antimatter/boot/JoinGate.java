package ee.vance.antimatter.boot;

import java.util.List;

/** Joining a world while the game still loads: goes with the split loading screen, which this version does not have yet. */
public final class JoinGate {
    private JoinGate() {
    }

    public static boolean on() { return false; }
    public static boolean joining() { return false; }
    public static void menu() { }
    public static List<String> report() { return List.of(); }
}
