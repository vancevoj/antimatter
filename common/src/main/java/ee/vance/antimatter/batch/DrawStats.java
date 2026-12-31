package ee.vance.antimatter.batch;

/**
 * Draw calls per frame (every VertexBuffer.draw), for {@code /antimatter batch}. Render thread only.
 */
public final class DrawStats {
    public static int frameDraws;
    public static int frameMainDraws;
    private static long sumDraws;
    private static long sumMainDraws;
    private static long frames;
    private static double lastAvgDraws;

    private DrawStats() {
    }

    public static void endFrame() {
        sumDraws += frameDraws;
        sumMainDraws += frameMainDraws;
        frames++;
        frameDraws = 0;
        frameMainDraws = 0;
        if (frames == 300) {
            lastAvgDraws = (double) sumDraws / frames;
            sumDraws = sumMainDraws = frames = 0;
        }
    }

    public static double avgDraws() {
        return lastAvgDraws;
    }
}
