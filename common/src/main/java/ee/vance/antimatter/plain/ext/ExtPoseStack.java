package ee.vance.antimatter.plain.ext;

/** Small additions to this version's class, so the shared source finds what later versions have. */
public interface ExtPoseStack {
    default void mulPose(org.joml.Matrix4f m) { ((com.mojang.blaze3d.vertex.PoseStack) this).mulPoseMatrix(m); }
}
