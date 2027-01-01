package ee.vance.antimatter.plain.ext;

public interface ExtBox {
    default boolean antimatter$isInfinite() { return this == net.minecraftforge.common.extensions.IForgeBlockEntity.INFINITE_EXTENT_AABB; }
}
