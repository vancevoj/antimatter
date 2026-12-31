package ee.vance.antimatter.plain.ext;

/** Small additions to this version's class, so the shared source finds what later versions have. */
public interface ExtVertexFormat {
    private com.mojang.blaze3d.vertex.VertexFormat self() { return (com.mojang.blaze3d.vertex.VertexFormat) this; }
    default boolean contains(com.mojang.blaze3d.vertex.VertexFormatElement e) { return self().getElements().contains(e); }
    default int getOffset(com.mojang.blaze3d.vertex.VertexFormatElement e) {
        int at = 0;
        for (var x : self().getElements()) {
            if (x.equals(e)) return at;
            at += x.getByteSize();
        }
        return -1;
    }
}
