package ee.vance.antimatter.boot.cache;

/** The patches are applied once, when Antimatter is installed: nothing changes classes while the game runs. */
public final class TransformFront {
    private TransformFront() { }
    public static void install() { }
    static TransformFront get() { return null; }
    java.util.List<String> report() { return java.util.List.of(); }
}
