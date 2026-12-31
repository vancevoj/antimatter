package ee.vance.antimatter.boot;

import java.util.List;

/** Mod setup steps: there are none without a mod loader. */
final class SetupInventory {
    private SetupInventory() { }
    static void mark(String name) { }
    static void loaded() { }
    static List<String> report() { return List.of(); }
}
