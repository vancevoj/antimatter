package ee.vance.antimatter.memory;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class TemplatePosTest {
    @Test
    void equalPositionsBecomeOneObjectWithTheSameCoordinates() {
        for (int[] c : new int[][]{{0, 0, 0}, {63, 63, 63}, {5, 17, 40}, {-1, 0, 0}, {64, 2, 3}, {100, -7, 300}}) {
            BlockPos a = TemplatePos.of(new BlockPos(c[0], c[1], c[2]));
            BlockPos b = TemplatePos.of(new BlockPos(c[0], c[1], c[2]));
            assertSame(a, b);
            assertEquals(new BlockPos(c[0], c[1], c[2]), a);
            assertEquals(c[0], a.getX());
            assertEquals(c[1], a.getY());
            assertEquals(c[2], a.getZ());
        }
        assertNotSame(TemplatePos.of(new BlockPos(1, 2, 3)), TemplatePos.of(new BlockPos(3, 2, 1)));
    }

    @Test
    void mutablePositionsAreNeverShared() {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(1, 1, 1);
        assertSame(m, TemplatePos.of(m));
        assertNull(TemplatePos.of(null));
    }

    @Test
    void threadsAgreeOnOneInstance() throws Exception {
        ConcurrentHashMap<Long, BlockPos> seen = new ConcurrentHashMap<>();
        AtomicInteger wrong = new AtomicInteger();
        List<Thread> ts = new ArrayList<>();
        for (int t = 0; t < 6; t++) {
            Thread th = new Thread(() -> {
                for (int i = 0; i < 20000; i++) {
                    int x = i % 70, y = (i / 70) % 66, z = (i * 7) % 64;
                    BlockPos p = TemplatePos.of(new BlockPos(x, y, z));
                    if (p.getX() != x || p.getY() != y || p.getZ() != z) {
                        wrong.incrementAndGet();
                    }
                    BlockPos prev = seen.putIfAbsent(p.asLong(), p);
                    if (prev != null && prev != p) {
                        wrong.incrementAndGet();
                    }
                }
            });
            ts.add(th);
            th.start();
        }
        for (Thread th : ts) {
            th.join();
        }
        assertEquals(0, wrong.get());
    }
}
