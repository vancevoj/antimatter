package ee.vance.antimatter.oled;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Added to RenderSection and its rebuild task by the {@code oled} group: block changes and published meshes in
 * one sequence, so a mesh is trusted to show the world only when it was built after the section's last change.
 */
public interface OledSection {
    AtomicLong SEQ = new AtomicLong();

    long antimatter$oledDirtySeq();

    long antimatter$oledPublishedSeq();

    void antimatter$oledPublished(long taskSeq);

    /** Counters (stats): rebuild tasks run, compiled sections stamped, meshes published, of those with a task number. */
    java.util.concurrent.atomic.AtomicLongArray COUNTS = new java.util.concurrent.atomic.AtomicLongArray(4);

    /** The number of the rebuild task running on this thread (0: none). */
    ThreadLocal<long[]> RUNNING = ThreadLocal.withInitial(() -> new long[1]);

    /** Added to the rebuild task: when it was made (it snapshots the level then). */
    interface Task {
        long antimatter$oledSeq();

        void antimatter$oledMade(long seq);
    }

    /** Added to compiled sections: the number of the rebuild task that made it (0: not made by one). */
    interface Compiled {
        long antimatter$oledTask();
    }
}
