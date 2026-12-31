package ee.vance.antimatter.oled;

import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;
import java.nio.ByteBuffer;
import static org.junit.jupiter.api.Assertions.*;

class SkyQuadTest {
    private static ByteBuffer quad(float x, float y, float radius) {
        var buf = ByteBuffer.allocate(84).position(4);
        for (int i = 0; i < 4; i++) {
            buf.putFloat(x + ((i & 1) == 0 ? -radius : radius));
            buf.putFloat(y + ((i & 2) == 0 ? -radius : radius));
            buf.putFloat(-100).putLong(0);
        }
        return buf.flip().position(4);
    }

    @Test
    void requireSharedOutsidePlane() {
        var projection = new Matrix4f().perspective((float) Math.PI / 2, 1, .1f, 500);
        for (float sign : new float[]{-1, 1}) {
            assertTrue(SkyQuad.outside(projection, quad(0, sign * 135, 30), 20));
            assertTrue(SkyQuad.outside(projection, quad(sign * 135, 0, 30), 20));
            assertFalse(SkyQuad.outside(projection, quad(0, sign * 129, 30), 20));
            assertFalse(SkyQuad.outside(projection, quad(sign * 130, 0, 30), 20));
        }
        assertFalse(SkyQuad.outside(projection, quad(0, 0, 150), 20));
        assertFalse(SkyQuad.outside(projection, quad(Float.NaN, 145, 30), 20));
        assertFalse(SkyQuad.outside(projection, quad(145, 0, 30).limit(80), 20));
        assertFalse(SkyQuad.outside(projection.rotateY(.9f), quad(130, 0, 30), 20));
    }
}
