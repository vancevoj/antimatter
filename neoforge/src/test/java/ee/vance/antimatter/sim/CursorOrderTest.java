package ee.vance.antimatter.sim;

import net.minecraft.core.Cursor3D;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The collision walk's nested loops visit blocks in Cursor3D's order with Cursor3D's edge types. */
class CursorOrderTest {
    @Test
    void nestedLoopsMatchCursor3D() {
        SplittableRandom r = new SplittableRandom(3);
        for (int round = 0; round < 500; round++) {
            int x0 = r.nextInt(-20, 20), y0 = r.nextInt(-70, 300), z0 = r.nextInt(-20, 20);
            int x1 = x0 + r.nextInt(0, 6), y1 = y0 + r.nextInt(0, 6), z1 = z0 + r.nextInt(0, 6);
            List<String> want = new ArrayList<>(), got = new ArrayList<>();
            Cursor3D c = new Cursor3D(x0, y0, z0, x1, y1, z1);
            while (c.advance()) {
                want.add(c.nextX() + "," + c.nextY() + "," + c.nextZ() + ":" + c.getNextType());
            }
            int width = x1 - x0 + 1, height = y1 - y0 + 1, depth = z1 - z0 + 1;
            for (int cz = 0; cz < depth; cz++) for (int cy = 0; cy < height; cy++) for (int cx = 0; cx < width; cx++) {
                int type = 0;
                if (cx == 0 || cx == width - 1) type++;
                if (cy == 0 || cy == height - 1) type++;
                if (cz == 0 || cz == depth - 1) type++;
                got.add((x0 + cx) + "," + (y0 + cy) + "," + (z0 + cz) + ":" + type);
            }
            assertEquals(want, got);
        }
    }
}
