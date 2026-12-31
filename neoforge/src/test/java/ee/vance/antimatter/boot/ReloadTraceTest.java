package ee.vance.antimatter.boot;

import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.profiling.ProfilerFiller;
import org.junit.jupiter.api.Test;

import java.lang.ref.WeakReference;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class ReloadTraceTest {
    /** Finished traces are kept for /antimatter boot reloads; they must not keep the listeners (and their data) alive. */
    @Test
    void keptTracesDoNotPinListeners() throws Exception {
        PreparableReloadListener listener = new PreparableReloadListener() {
            @Override
            public CompletableFuture<Void> reload(PreparationBarrier barrier, ResourceManager rm, ProfilerFiller p1, ProfilerFiller p2,
                                                  Executor bg, Executor game) {
                return CompletableFuture.completedFuture(null);
            }
        };
        WeakReference<PreparableReloadListener> ref = new WeakReference<>(listener);
        ReloadTrace trace = ReloadTrace.start("test");
        assertNotNull(trace);
        trace.entry(listener);
        trace.finishWhen(CompletableFuture.completedFuture(null));
        listener = null;
        for (int i = 0; i < 50 && ref.get() != null; i++) {
            System.gc();
            Thread.sleep(10);
        }
        assertNull(ref.get(), "a finished trace still holds its listener");
    }
}
