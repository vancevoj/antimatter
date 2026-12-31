package ee.vance.antimatter.plain.ext;

/** Small additions to this version's class, so the shared source finds what later versions have. */
public interface ExtPose {
    private com.mojang.blaze3d.vertex.PoseStack.Pose self() { return (com.mojang.blaze3d.vertex.PoseStack.Pose) this; }
    /** This version never stretches normals back to length one. */
    default org.joml.Vector3f transformNormal(float x, float y, float z, org.joml.Vector3f to) { return self().normal().transform(x, y, z, to); }
}
