package ee.vance.antimatter.sim;

import java.util.function.BooleanSupplier;

/** Counters of sim.eagerSave (the walk itself is in the patch of ChunkMap). */
public final class EagerSave {
    /** A chunk that could not be saved for another reason than its pause (still being made, at the edge) is asked again after this many milliseconds. */
    public static final long AGAIN = 500;
    /** The entities of a level are written over this many ticks. */
    public static final int TICKS = 60;
    /** The save every five minutes is running, on the server thread. */
    public static boolean autosave;
    public static long skipped, asked, spread;

    /** What the patch adds to a level's entities. */
    public interface Entities {
        void am$paused(BooleanSupplier paused);
    }

    private EagerSave() {
    }

    public static String stats() {
        return "chunks waiting to be saved: asked " + asked + ", ticks without a walk " + skipped + ", autosaves spread over ticks " + spread;
    }
}
