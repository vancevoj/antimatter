package ee.vance.antimatter.sim;

import java.util.function.LongPredicate;

/**
 * Scheduled ticks that are due in a chunk beyond the simulation distance (water and leaves at the edge of new land stay
 * due there for hours) are not asked for again every tick: their chunk rests until its simulation level lets it tick.
 */
public final class TickRest {
    /** What the patch adds to the game's table of scheduled ticks. */
    public interface Table {
        /** {@code simulated}: whether blocks tick at all in this chunk, as the level answers it. */
        void am$simulated(LongPredicate simulated);

        void am$wake(long chunk);
    }

    /** What the patch adds to the tracker of simulation levels: the tables that hear of chunks that may tick again. */
    public interface Tracker {
        void am$tables(Table blocks, Table fluids);
    }

    public static long rested, woken;

    private TickRest() {
    }

    public static String stats() {
        return "chunks with due ticks beyond the simulation distance: rested " + rested + ", woken " + woken;
    }
}
