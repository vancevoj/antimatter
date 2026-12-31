package ee.vance.antimatter.gpu.gl;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ClearWidthTest {
    @Test
    void patternNeverCrossesTheStoreEnd() {
        for (int bytes = 1; bytes <= 65536; bytes++) {
            int width = GlBufferInit.clearWidth(bytes);
            assertEquals(0, bytes % width);
            assertEquals(bytes % 16 == 0 ? 16 : bytes % 4 == 0 ? 4 : 1, width);
        }
        assertEquals(16, GlBufferInit.clearWidth(256L << 20));
        assertEquals(4, GlBufferInit.clearWidth(18407 * 28L));
        assertEquals(1, GlBufferInit.clearWidth(Integer.MAX_VALUE));
    }

    @Test
    void subrangesCoverEveryNewByteWithoutPassingTheEnd() {
        for (long size = 256; size < 512; size++) {
            for (long prefix = 0; prefix < size; prefix++) {
                long start = GlBufferInit.floor16(prefix);
                long end = GlBufferInit.floor16(size);
                assertEquals(0L, start % 16);
                assertEquals(0L, (end - start) % 16);
                org.junit.jupiter.api.Assertions.assertTrue(0 <= start && start <= prefix && start <= end);
                org.junit.jupiter.api.Assertions.assertTrue(end <= size && size - end < 16);
            }
        }
    }
}
