package ee.vance.antimatter.cull;

import java.util.concurrent.atomic.AtomicLong;

/** Added to RenderSection and its rebuild task by the cull group: is the drawn mesh built after the last block change? */
public interface CullSection {
    AtomicLong SEQ = new AtomicLong();
    /** The number of the rebuild task running on this thread (0: none). */
    ThreadLocal<long[]> RUNNING = ThreadLocal.withInitial(() -> new long[1]);

    long antimatter$dirtySeq();

    long antimatter$publishedSeq();

    void antimatter$published(long taskSeq);

    /** Added to compiled sections: the number of the rebuild task that made it (0: not made by one). */
    interface Compiled {
        long antimatter$cullTask();
    }
}
