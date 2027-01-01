package ee.vance.antimatter.plain.ext;

/** Small additions to Minecraft's own class, the same answers a game without other mods always gives. */
public interface ExtVertexConsumer {
    default void putBulkData(com.mojang.blaze3d.vertex.PoseStack.Pose pose, net.minecraft.client.renderer.block.model.BakedQuad quad, float r, float g, float b, float a, int light, int overlay, boolean readColor) {
        ((com.mojang.blaze3d.vertex.VertexConsumer) this).putBulkData(pose, quad, new float[]{1.0F, 1.0F, 1.0F, 1.0F}, r, g, b, a, new int[]{light, light, light, light}, overlay, readColor);
    }

    default int antimatter$applyBakedLighting(int packed, java.nio.ByteBuffer vertex) { return packed; }
    default void antimatter$applyBakedNormals(org.joml.Vector3f normal, java.nio.ByteBuffer vertex, org.joml.Matrix3f pose) { }
}
