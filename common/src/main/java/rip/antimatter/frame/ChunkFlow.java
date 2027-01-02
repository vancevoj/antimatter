package rip.antimatter.frame;

import rip.antimatter.core.Feature;

/** Yield between complete packets. Never reorder a chunk and its dependent block or entity updates. */
public final class ChunkFlow {
    private static long burst,frame;
    private static int applied;
    private static boolean drain;
    private ChunkFlow() {}
    public static void begin() {
        applied=0;
        frame=System.nanoTime();
        drain=burst!=0 && frame-burst>=20000000L;
    }
    public static void chunk() {
        if (!Feature.CHUNK_PACE.on()) return;
        if (burst==0) burst=System.nanoTime();
        applied++;
    }
    public static boolean stop(boolean empty) {
        if (empty) { burst=0; return true; }
        if (drain || applied<2 || !Feature.CHUNK_PACE.on()) return false;
        long now=System.nanoTime();
        return now-frame>=2000000L && now-burst<20000000L;
    }
}
