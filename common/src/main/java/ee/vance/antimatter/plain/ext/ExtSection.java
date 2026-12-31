package ee.vance.antimatter.plain.ext;

/** Small additions to this version's class, so the shared source finds what later versions have. */
public interface ExtSection {
    default boolean isAxisAlignedWith(int x, int y, int z) {
        var o = ((net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection) this).getOrigin();
        return x == o.getX() / 16 || z == o.getZ() / 16 || y == o.getY() / 16;
    }
}
