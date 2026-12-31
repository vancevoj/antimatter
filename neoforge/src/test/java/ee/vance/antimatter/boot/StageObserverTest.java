package ee.vance.antimatter.boot;

import org.junit.jupiter.api.Test;
import java.util.function.Consumer;
import static org.junit.jupiter.api.Assertions.*;

class StageObserverTest {
    private static final class Recorder {
        private long count;
        private void update() { count += Math.max(1, System.nanoTime()); }
        Consumer<Object> listen() { return e -> update(); }
    }

    private static final class Renderer {
        private Runnable draw;
        private void render() { draw.run(); }
        Consumer<Object> listen() { return e -> render(); }
        Consumer<Object> observe() { return e -> {}; }
    }

    private static boolean safe(Class<?> type, String method) {
        return StageObserver.check(new BusListeners.Target(type.getName().replace('.', '/'), method));
    }

    @Test void countersAreSafe() {
        assertTrue(safe(Recorder.class, "update"));
        assertTrue(safe(Recorder.class, null));
    }

    @Test void unknownCallbacksAndAmbiguousLambdasBlockReuse() {
        assertFalse(safe(Renderer.class, "render"));
        assertFalse(safe(Renderer.class, null));
        assertFalse(safe(Recorder.class, "absent"));
        assertFalse(StageObserver.check(new BusListeners.Target("missing/Listener", null)));
    }
}
