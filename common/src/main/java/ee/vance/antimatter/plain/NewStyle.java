package ee.vance.antimatter.plain;

import com.mojang.blaze3d.vertex.VertexConsumer;

/** For the self-tests: a consumer that only hears whole vertices, in the outline of later versions. */
public abstract class NewStyle implements VertexConsumer {
    @Override public final void vertex(float x, float y, float z, float r, float g, float b, float a, float u, float v, int overlay, int light, float nx, float ny, float nz) {
        addVertex(x, y, z, Old.argb(r, g, b, a), u, v, overlay, light, nx, ny, nz);
    }
    private static VertexConsumer no() { throw new IllegalStateException("unexpected call"); }
    @Override public VertexConsumer vertex(double x, double y, double z) { return no(); }
    @Override public VertexConsumer color(int r, int g, int b, int a) { return no(); }
    @Override public VertexConsumer uv(float u, float v) { return no(); }
    @Override public VertexConsumer overlayCoords(int u, int v) { return no(); }
    @Override public VertexConsumer uv2(int u, int v) { return no(); }
    @Override public VertexConsumer normal(float x, float y, float z) { return no(); }
    @Override public void endVertex() { }
    @Override public void defaultColor(int r, int g, int b, int a) { }
    @Override public void unsetDefaultColor() { }
}
