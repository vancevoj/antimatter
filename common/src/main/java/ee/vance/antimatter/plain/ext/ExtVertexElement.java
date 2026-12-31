package ee.vance.antimatter.plain.ext;

/** Small additions to this version's class, so the shared source finds what later versions have. */
public interface ExtVertexElement {
    /** The number later versions give it: where it is in a table of offsets. */
    default int id() {
        var e = (com.mojang.blaze3d.vertex.VertexFormatElement) this;
        return switch (e.getUsage()) {
            case POSITION -> 0;
            case COLOR -> 1;
            case UV -> 2 + e.getIndex();
            case NORMAL -> 5;
            default -> 31;
        };
    }
    default int mask() { return 1 << id(); }
}
