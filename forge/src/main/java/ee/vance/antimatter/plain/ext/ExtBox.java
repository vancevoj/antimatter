package ee.vance.antimatter.plain.ext;

public interface ExtBox {
    default boolean isInfinite() { return this == net.minecraftforge.common.extensions.IForgeBlockEntity.INFINITE_EXTENT_AABB; }
}
