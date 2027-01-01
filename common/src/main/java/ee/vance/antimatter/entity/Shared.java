package ee.vance.antimatter.entity;

import net.minecraft.util.*;

/** Lists the game asks for all the time (see install/Swaps). Nobody may change them. */
public final class Shared {
    private static final EnumFacing[] FACINGS = EnumFacing.values();
    private static final BlockRenderLayer[] LAYERS = BlockRenderLayer.values();

    private Shared() {
    }

    public static EnumFacing[] facings() { return FACINGS; }
    public static BlockRenderLayer[] layers() { return LAYERS; }
}
