package ee.vance.antimatter.gpu;

/** A GPU resource could not be created (shader compile or link failure, unsupported format or capability). */
public final class GpuException extends RuntimeException {
    public GpuException(String message) {
        super(message);
    }
}
