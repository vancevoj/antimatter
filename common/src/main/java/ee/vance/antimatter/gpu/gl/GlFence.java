package ee.vance.antimatter.gpu.gl;

import ee.vance.antimatter.gpu.GpuFence;
import org.lwjgl.opengl.GL32C;

/** GL sync object behind a reusable fence. Only the first ordinary poll or timed wait requests a flush. */
final class GlFence implements GpuFence {
    private long sync;
    private boolean flushed;
    private boolean failed;

    void arm() {
        if (sync != 0) {
            GL32C.glDeleteSync(sync);
        }
        sync = GL32C.glFenceSync(GL32C.GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
        flushed = false;
        failed = false;
    }

    @Override
    public boolean armed() {
        return sync != 0;
    }

    @Override
    public boolean poll() {
        return await(0L);
    }

    @Override
    public boolean pollSubmitted() {
        return check(0L, false);
    }

    @Override
    public boolean await(long timeoutNs) {
        return check(timeoutNs, !flushed);
    }

    private boolean check(long timeoutNs, boolean flush) {
        if (sync == 0) {
            return true;
        }
        int s = GL32C.glClientWaitSync(sync, flush ? GL32C.GL_SYNC_FLUSH_COMMANDS_BIT : 0, timeoutNs);
        flushed |= flush;
        if (s == GL32C.GL_WAIT_FAILED) {
            failed = true;
            return true;
        }
        return s != GL32C.GL_TIMEOUT_EXPIRED;
    }

    @Override
    public boolean failed() {
        return failed;
    }

    @Override
    public void reset() {
        if (sync != 0) {
            GL32C.glDeleteSync(sync);
            sync = 0;
        }
    }

    @Override
    public void close() {
        reset();
    }
}
