package ee.vance.antimatter.gpu.gl;

import ee.vance.antimatter.gpu.OcclusionQuery;
import org.lwjgl.opengl.GL15C;

/** GL_SAMPLES_PASSED query object. */
final class GlOcclusionQuery implements OcclusionQuery {
    final int id = GL15C.glGenQueries();

    @Override
    public long poll() {
        if (GL15C.glGetQueryObjecti(id, GL15C.GL_QUERY_RESULT_AVAILABLE) == 0) {
            return -1;
        }
        return Integer.toUnsignedLong(GL15C.glGetQueryObjecti(id, GL15C.GL_QUERY_RESULT));
    }

    @Override
    public long await() {
        return Integer.toUnsignedLong(GL15C.glGetQueryObjecti(id, GL15C.GL_QUERY_RESULT));
    }

    @Override
    public void close() {
        GL15C.glDeleteQueries(id);
    }
}
