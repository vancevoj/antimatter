package ee.vance.antimatter.chunks;

import ee.vance.antimatter.core.Feature;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.phys.AABB;
import org.joml.Matrix4f;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BuildOrderTest {
    /** A task for a section centred at (x, 0, z); the camera looks down -z from the origin. */
    static final class T implements BuildOrder.Task {
        final String name;
        final double dist0;
        final AABB box;
        final AtomicBoolean cancelled = new AtomicBoolean();

        T(String name, double x, double z, double dist0) {
            this.name = name;
            this.box = new AABB(x - 8, -8, z - 8, x + 8, 8, z + 8);
            this.dist0 = dist0;
        }

        @Override
        public boolean antimatter$cancelled() {
            return cancelled.get();
        }

        @Override
        public double antimatter$dist0() {
            return dist0;
        }

        @Override
        public AABB antimatter$box() {
            return box;
        }

        @Override
        public String toString() {
            return name;
        }
    }

    private static void view() {
        Frustum f = new Frustum(new Matrix4f(), new Matrix4f().perspective((float) Math.toRadians(70), 16f / 9f, 0.05f, 1000f));
        f.prepare(0, 0, 0);
        BuildOrder.frame(f, 0, 0, 0);
    }

    @AfterEach
    void restore() {
        Feature.BUILD_ORDER.labSet(Feature.BUILD_ORDER.defaultOn);
        BuildOrder.pollEnd();
    }

    @Test
    void offKeepsVanillaOrder() {
        Feature.BUILD_ORDER.labSet(false);
        BuildOrder.High high = new BuildOrder.High();
        BuildOrder.Low low = new BuildOrder.Low();
        T a = new T("a", 0, 200, 9), b = new T("b", 0, -20, 1), c = new T("c", 0, -100, 5);
        low.offer(a);
        low.offer(b);
        low.offer(c);
        assertSame(a, low.poll()); // arrival order
        assertSame(b, low.poll());
        assertSame(c, low.poll());
        high.offer(a);
        high.offer(b);
        high.offer(c);
        assertSame(b, high.poll()); // distance at creation
        assertSame(c, high.poll());
        assertSame(a, high.poll());
        assertNull(high.poll());
    }

    @Test
    void inViewNearestFirstThenOutOfView() {
        Feature.BUILD_ORDER.labSet(true);
        view();
        new BuildOrder.High();
        BuildOrder.Low low = new BuildOrder.Low();
        T behindNear = new T("behindNear", 0, 20, 0);
        T aheadFar = new T("aheadFar", 0, -300, 0);
        T aheadNear = new T("aheadNear", 0, -40, 0);
        low.offer(behindNear);
        low.offer(aheadFar);
        low.offer(aheadNear);
        assertEquals(3, low.size());
        assertSame(aheadNear, low.poll());
        assertSame(aheadFar, low.poll());
        assertSame(behindNear, low.poll()); // out of view work still runs once nothing in view waits
        assertTrue(low.isEmpty());
    }

    @Test
    void cancelledTasksAreDropped() {
        Feature.BUILD_ORDER.labSet(true);
        view();
        new BuildOrder.High();
        BuildOrder.Low low = new BuildOrder.Low();
        T a = new T("a", 0, -40, 0), b = new T("b", 0, -80, 0);
        low.offer(a);
        low.offer(b);
        a.cancelled.set(true);
        long merged = BuildOrder.merged;
        assertSame(b, low.poll());
        assertEquals(merged + 1, BuildOrder.merged);
        assertNull(low.poll());
    }

    @Test
    void outOfViewYieldsToTheOtherQueueOnlyInsidePollTask() {
        Feature.BUILD_ORDER.labSet(true);
        view();
        BuildOrder.High high = new BuildOrder.High();
        BuildOrder.Low low = new BuildOrder.Low();
        T rebuildBehind = new T("rebuildBehind", 0, 30, 0);
        T newAhead = new T("newAhead", 0, -60, 0);
        high.offer(rebuildBehind);
        low.offer(newAhead);
        BuildOrder.pollStart();
        assertNull(high.poll()); // vanilla's pollTask then takes the low queue's task
        assertSame(newAhead, low.poll());
        assertSame(rebuildBehind, high.poll()); // nothing in view left
        BuildOrder.pollEnd();
        // outside pollTask (vanilla's clear loop) every queue hands out its own tasks
        high.offer(rebuildBehind);
        low.offer(newAhead);
        assertSame(rebuildBehind, high.poll());
        high.offer(rebuildBehind);
        high.clear();
        assertTrue(high.isEmpty());
    }

    @Test
    void switchingOffMidQueueRestoresArrivalOrder() {
        Feature.BUILD_ORDER.labSet(true);
        view();
        new BuildOrder.High();
        BuildOrder.Low low = new BuildOrder.Low();
        T first = new T("first", 0, 30, 0), second = new T("second", 0, -60, 0);
        low.offer(first);
        low.offer(second);
        Feature.BUILD_ORDER.labSet(false);
        assertSame(first, low.poll());
        assertSame(second, low.poll());
    }
}
