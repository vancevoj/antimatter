package ee.vance.antimatter.gpu.gl;

import ee.vance.antimatter.gpu.TimerPool;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL33C;

/** GL timestamp queries (glQueryCounter, GL_TIMESTAMP is in ns). */
final class GlTimerPool implements TimerPool {
    final int[] ids;

    GlTimerPool(int size) {
        ids = new int[size];
        GL15C.glGenQueries(ids);
    }

    void write(int index) {
        GL33C.glQueryCounter(ids[index], GL33C.GL_TIMESTAMP);
    }

    @Override
    public int size() {
        return ids.length;
    }

    @Override
    public boolean available(int index) {
        return GL15C.glGetQueryObjecti(ids[index], GL15C.GL_QUERY_RESULT_AVAILABLE) != 0;
    }

    @Override
    public boolean availableRange(int first, int count) {
        // ARB_timer_query orders availability for queries of the same type. Every slot uses GL_TIMESTAMP.
        return available(first + count - 1);
    }

    @Override
    public long valueNs(int index) {
        return GL33C.glGetQueryObjecti64(ids[index], GL15C.GL_QUERY_RESULT);
    }

    @Override
    public void close() {
        GL15C.glDeleteQueries(ids);
    }
}
