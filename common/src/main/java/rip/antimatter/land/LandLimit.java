package rip.antimatter.land;

import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL31C;

/** How much the graphics card takes in one list of numbers. Four bytes each, see {@link rip.antimatter.scale.Own#gl}. */
final class LandLimit {
    private LandLimit() {
    }

    static long elements() {
        return Math.max(65536, GL11C.glGetInteger(GL31C.GL_MAX_TEXTURE_BUFFER_SIZE));
    }
}
