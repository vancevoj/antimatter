package ee.vance.antimatter.chunks;

import ee.vance.antimatter.core.Feature;
import net.minecraft.client.renderer.culling.Frustum;
import org.joml.Matrix4f;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Deferred uploads in view and nearest first, but every buffer still sees its uploads in arrival order. */
class UploadOrderTest {
    private final List<String> ran = new ArrayList<>();

    private void group(UploadQueue q, String name, double z, Object buffer) {
        UploadQueue.Group g = UploadQueue.open(false, new BuildOrderTest.T(name, 0, z, 0));
        UploadQueue.noteBuffer(buffer);
        q.offer(() -> ran.add(name));
        UploadQueue.close(g);
    }

    private static void view() {
        Frustum f = new Frustum(new Matrix4f(), new Matrix4f().perspective((float) Math.toRadians(70), 16f / 9f, 0.05f, 1000f));
        f.prepare(0, 0, 0);
        BuildOrder.frame(f, 0, 0, 0);
    }

    @AfterEach
    void restore() {
        Feature.BUILD_ORDER.labSet(Feature.BUILD_ORDER.defaultOn);
    }

    @Test
    void nearestInViewFirstButBufferOrderKept() {
        Feature.BUILD_ORDER.labSet(true);
        view();
        UploadQueue q = new UploadQueue();
        Object x = new Object(), y = new Object(), z = new Object(), w = new Object();
        group(q, "farX", -300, x);
        group(q, "behindY", 20, y);
        group(q, "nearX", -30, x); // same buffer as farX: must not overtake it
        group(q, "farZ", -200, z);
        group(q, "nearW", -40, w);
        q.drain(Long.MAX_VALUE, Long.MAX_VALUE, 0);
        assertEquals(List.of("farX", "nearX", "nearW", "farZ", "behindY"), ran);
    }

    @Test
    void exhaustedBatchKeepsAWholeSectionAndAnUrgentEdit() {
        Feature.BUILD_ORDER.labSet(false);
        UploadQueue q = new UploadQueue();
        Object edited = new Object();
        group(q, "old", 0, edited);
        UploadQueue.Group first = UploadQueue.open(false);
        UploadQueue.noteBuffer(new Object());
        q.offer(() -> ran.add("solid"));
        q.offer(() -> ran.add("plants"));
        UploadQueue.close(first);
        group(q, "later", 0, new Object());
        UploadQueue.Group urgent = UploadQueue.open(true);
        UploadQueue.noteBuffer(edited);
        q.offer(() -> ran.add("edit"));
        UploadQueue.close(urgent);
        // Use zero allowance to force the boundary without depending on wall-clock speed.
        assertEquals(1, q.drain(0, Long.MAX_VALUE, 1).left());
        assertEquals(List.of("old", "edit", "solid", "plants"), ran);
        assertEquals(0, q.drain(0, Long.MAX_VALUE, 1).left());
        assertEquals("later", ran.getLast());
        assertEquals(0, q.size());
    }

    @Test
    void offKeepsArrivalOrder() {
        Feature.BUILD_ORDER.labSet(false);
        UploadQueue q = new UploadQueue();
        group(q, "a", -300, new Object());
        group(q, "b", 20, new Object());
        group(q, "c", -30, new Object());
        q.drain(Long.MAX_VALUE, Long.MAX_VALUE, 0);
        assertEquals(List.of("a", "b", "c"), ran);
    }
}
