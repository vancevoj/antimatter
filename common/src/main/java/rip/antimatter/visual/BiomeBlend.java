package rip.antimatter.visual;

import net.minecraft.util.BlockPos;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.biome.BiomeGenBase;

/** Tint samples belong to the client chunk cache used for this mesh. */
public final class BiomeBlend {
    private BiomeBlend() {}
    public static int color(IBlockAccess world, BlockPos pos, int layer, int radius) {
        int x = pos.getX(), y = pos.getY(), z = pos.getZ();
        BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();
        int red = 0, green = 0, blue = 0;
        for (int row = z - radius; row <= z + radius; row++) {
            for (int column = x - radius; column <= x + radius; column++) {
                cell.set(column, y, row);
                BiomeGenBase biome = world.getBiomeGenForCoords(cell);
                int color = layer == 0 ? biome.getGrassColorAtPos(cell) :
                        layer == 1 ? biome.getFoliageColorAtPos(cell) : biome.waterColorMultiplier;
                red += color >> 16 & 255;
                green += color >> 8 & 255;
                blue += color & 255;
            }
        }
        int cells = (2 * radius + 1) * (2 * radius + 1);
        return red / cells << 16 | green / cells << 8 | blue / cells;
    }
}
