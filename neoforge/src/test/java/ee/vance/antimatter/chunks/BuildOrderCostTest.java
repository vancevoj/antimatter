package ee.vance.antimatter.chunks;

import ee.vance.antimatter.core.Feature;
import net.minecraft.client.renderer.culling.Frustum;
import org.joml.Matrix4f;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Cost of the mailbox side: offer N tasks, then poll them all with the view moving every 40 polls (a re-key each time). */
class BuildOrderCostTest {
    @AfterEach
    void restore() {
        Feature.BUILD_ORDER.labSet(Feature.BUILD_ORDER.defaultOn);
    }

    @Test
    void rekeyCost() throws ReflectiveOperationException {
        Feature.BUILD_ORDER.labSet(true);
        for (int n : new int[]{2_000, 10_000, 60_000}) {
            Random r = new Random(1);
            new BuildOrder.High();
            BuildOrder.Low low = new BuildOrder.Low();
            // The old 34 ms spin cost 61 seconds per build, and was included in the poll timings.
            // Advance only this test queue past its cooldown, leaving every real poll and re-key intact.
            Object heap = low.heap;
            Field keyedAt = heap.getClass().getDeclaredField("keyedAt");
            keyedAt.setAccessible(true);
            view(0);
            long t0 = System.nanoTime();
            for (int i = 0; i < n; i++) {
                low.offer(new BuildOrderTest.T("t" + i, r.nextInt(1024) - 512, r.nextInt(1024) - 512, 0));
            }
            long t1 = System.nanoTime();
            long rekeys = BuildOrder.rekeys;
            int polled = 0;
            long pollNs = 0;
            long worst = 0;
            while (!low.isEmpty()) {
                if (polled % 40 == 0) {
                    view(polled);
                    keyedAt.setLong(heap, System.nanoTime() - 60_000_000_000L);
                }
                long a = System.nanoTime();
                low.poll();
                long elapsed = System.nanoTime() - a;
                pollNs += elapsed;
                worst = Math.max(worst, elapsed);
                polled++;
            }
            assertEquals(n, polled);
            assertEquals(n / 40, BuildOrder.rekeys - rekeys);
            System.out.printf("BuildOrder cost: %d tasks: offer %.0f ns each, poll %.1f us each incl. %d re-keys, worst poll (a full re-key) %.2f ms%n",
                    n, (t1 - t0) / (double) n, pollNs / 1e3 / n, BuildOrder.rekeys - rekeys, worst / 1e6);
        }
    }

    private static void view(int step) {
        Frustum f = new Frustum(new Matrix4f().rotateY(step * 0.01f), new Matrix4f().perspective((float) Math.toRadians(70), 16f / 9f, 0.05f, 1000f));
        f.prepare(step, 0, 0);
        BuildOrder.frame(f, step, 0, 0);
    }
}
