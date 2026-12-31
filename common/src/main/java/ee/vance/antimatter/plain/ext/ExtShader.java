package ee.vance.antimatter.plain.ext;

/** Small additions to this version's class, so the shared source finds what later versions have. */
public interface ExtShader {
    /** What every draw sets before the shader is used: this version writes it out at each place that draws. */
    default void setDefaultUniforms(com.mojang.blaze3d.vertex.VertexFormat.Mode mode, org.joml.Matrix4f view, org.joml.Matrix4f projection, com.mojang.blaze3d.platform.Window window) {
        ee.vance.antimatter.plain.OldGame.uniforms((net.minecraft.client.renderer.ShaderInstance) this, mode, view, projection, window);
    }
}
