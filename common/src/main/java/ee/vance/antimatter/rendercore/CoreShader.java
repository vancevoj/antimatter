package ee.vance.antimatter.rendercore;

/** Duck interface on vanilla's {@code ShaderInstance} (render core mixin). */
public interface CoreShader {
    /** The vertex shader never reads gl_VertexID (its source, read once from GL), so a draw may start at any vertex. */
    boolean antimatter$vertexIdFree();
}
