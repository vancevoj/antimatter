package ee.vance.antimatter.plain.ext;

/** Small additions to this version's class, so the shared source finds what later versions have. */
public interface ExtRenderType {
    private net.minecraft.client.renderer.RenderType self() { return (net.minecraft.client.renderer.RenderType) this; }
    default int antimatter$getChunkLayerId() { return self().chunkLayerId; }
    default boolean sortOnUpload() { return self().sortOnUpload; }
    default void draw(com.mojang.blaze3d.vertex.MeshData mesh) {
        self().setupRenderState();
        com.mojang.blaze3d.vertex.BufferUploader.drawWithShader(mesh);
        self().clearRenderState();
    }
}
