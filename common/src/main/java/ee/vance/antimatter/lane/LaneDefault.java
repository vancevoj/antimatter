package ee.vance.antimatter.lane;

/**
 * Where the drawing thread is on by itself: Linux with some cores to spare. Seen there: the walk through all pictures on
 * Vulkan, both loaders, few cores. Not with Intel graphics (Lane.able), Windows and macOS before somebody saw it running
 * there. No Minecraft classes.
 */
public final class LaneDefault {
    private static final boolean PROVEN = true;
    public static final boolean ON = PROVEN && System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("linux") && Runtime.getRuntime().availableProcessors() >= 6;

    private LaneDefault() {
    }
}
