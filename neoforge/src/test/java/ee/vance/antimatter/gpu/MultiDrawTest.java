package ee.vance.antimatter.gpu;

import org.junit.jupiter.api.Test;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The draw list keeps glMultiDrawElementsBaseVertex arrays and writes the same draws as indirect commands. */
class MultiDrawTest {
    @Test
    void growsAndWritesIndirectCommands() {
        try (MultiDraw m = new MultiDraw(1)) {
            for (int i = 0; i < 5; i++) {
                m.add(6 * (i + 1), 4L * 6 * i, 100 * i);
            }
            assertEquals(5, m.size());
            assertEquals(18, MemoryUtil.memGetInt(m.countsAddress() + 8));
            assertEquals(4L * 6 * 3, MemoryUtil.memGetAddress(m.offsetsAddress() + 3L * org.lwjgl.system.Pointer.POINTER_SIZE));
            ByteBuffer b = MemoryUtil.memAlloc(5 * 20);
            try {
                assertEquals(100, m.writeIndirect(MemoryUtil.memAddress(b), 4));
                // draw 2: count 18, 1 instance, first index 12, base vertex 200, base instance 0
                assertEquals(18, b.getInt(40));
                assertEquals(1, b.getInt(44));
                assertEquals(12, b.getInt(48));
                assertEquals(200, b.getInt(52));
                assertEquals(0, b.getInt(56));
            } finally {
                MemoryUtil.memFree(b);
            }
            m.clear();
            assertEquals(0, m.size());
        }
    }
}
