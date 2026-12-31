package ee.vance.antimatter.gpu;

/** A compiled render pipeline: shaders, vertex layout, uniform slots and all fixed-function state. */
public interface Pipeline extends AutoCloseable {
    PipelineDesc desc();

    @Override
    void close();
}
