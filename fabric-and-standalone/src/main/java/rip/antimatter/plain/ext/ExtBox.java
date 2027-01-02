package rip.antimatter.plain.ext;

/** Small additions to Minecraft's own class, the same answers a game without other mods always gives. */
public interface ExtBox {
    default boolean antimatter$isInfinite() { return this == rip.antimatter.plain.BlockEntityBoxes.INFINITE; }
}
