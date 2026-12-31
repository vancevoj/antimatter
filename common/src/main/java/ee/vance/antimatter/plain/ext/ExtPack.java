package ee.vance.antimatter.plain.ext;

/** Small additions to this version's class, so the shared source finds what later versions have. */
public interface ExtPack {
    default com.mojang.blaze3d.vertex.ByteBufferBuilder buffer(net.minecraft.client.renderer.RenderType type) { return ((net.minecraft.client.renderer.SectionBufferBuilderPack) this).builder(type).memory(); }
}
