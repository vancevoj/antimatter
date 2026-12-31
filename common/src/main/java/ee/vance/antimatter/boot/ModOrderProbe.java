package ee.vance.antimatter.boot;

import java.util.List;

/** Load order of other mods: there are none. */
public final class ModOrderProbe {
    private ModOrderProbe() { }
    public static void check(String when) { }
    public static void order() { }
    public static List<String> report() { return List.of(); }
}
