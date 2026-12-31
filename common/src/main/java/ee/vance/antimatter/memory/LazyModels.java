package ee.vance.antimatter.memory;

/** Models baked when they are first needed: later on this version, which keeps them under other keys. */
public final class LazyModels {
    private LazyModels() {
    }

    public static void loadDone() { }
    public static void logLoaded() { }
    public static void prepare(Object stateOrItem) { }
    public static String line() { return "lazy models: not on this version yet"; }
}
