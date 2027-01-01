package ee.vance.antimatter.plain.ext;

/** Small additions to this version's class, so the shared source finds what later versions have. */
public interface ExtVertexConsumer {
    private com.mojang.blaze3d.vertex.VertexConsumer self() { return (com.mojang.blaze3d.vertex.VertexConsumer) this; }
    default com.mojang.blaze3d.vertex.VertexConsumer addVertex(float x, float y, float z) { return self().vertex((double) x, (double) y, (double) z); }
    default com.mojang.blaze3d.vertex.VertexConsumer addVertex(org.joml.Matrix4f m, float x, float y, float z) { return self().vertex(m, x, y, z); }
    /** A whole vertex, ended. */
    default void addVertex(float x, float y, float z, int argb, float u, float v, int overlay, int light, float nx, float ny, float nz) {
        self().vertex(x, y, z, (argb >> 16 & 255) / 255.0F, (argb >> 8 & 255) / 255.0F, (argb & 255) / 255.0F, (argb >>> 24) / 255.0F, u, v, overlay, light, nx, ny, nz);
    }
    default com.mojang.blaze3d.vertex.VertexConsumer setColor(int r, int g, int b, int a) { return self().color(r, g, b, a); }
    default com.mojang.blaze3d.vertex.VertexConsumer setColor(float r, float g, float b, float a) { return self().color(r, g, b, a); }
    default com.mojang.blaze3d.vertex.VertexConsumer setColor(int argb) { return self().color(argb); }
    default com.mojang.blaze3d.vertex.VertexConsumer setUv(float u, float v) { return self().uv(u, v); }
    default com.mojang.blaze3d.vertex.VertexConsumer setUv1(int u, int v) { return self().overlayCoords(u, v); }
    default com.mojang.blaze3d.vertex.VertexConsumer setOverlay(int packed) { return self().overlayCoords(packed); }
    default com.mojang.blaze3d.vertex.VertexConsumer setUv2(int u, int v) { return self().uv2(u, v); }
    default com.mojang.blaze3d.vertex.VertexConsumer setLight(int packed) { return self().uv2(packed); }
    default com.mojang.blaze3d.vertex.VertexConsumer setNormal(float x, float y, float z) { return self().normal(x, y, z); }
    default int antimatter$applyBakedLighting(int packed, java.nio.ByteBuffer vertex) { return packed; }
    default void antimatter$applyBakedNormals(org.joml.Vector3f normal, java.nio.ByteBuffer vertex, org.joml.Matrix3f pose) { }
}
