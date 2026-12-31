package ee.vance.antimatter.replay;

/** Added to ByteBufferBuilder by a mixin: marks the recorder's own buffers, so writes anywhere else are foreign. */
public interface RecorderMark {
    boolean antimatter$isRecorder();

    void antimatter$setRecorder(boolean recorder);
}
