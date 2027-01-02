package rip.antimatter.visual;

import net.minecraft.world.IBlockAccess;
import net.minecraft.world.biome.BiomeGenBase;

/** Tint samples belong to the client chunk cache used for this mesh. */
public final class BiomeBlend {
    private BiomeBlend() {}
    public static int color(IBlockAccess world, int x, int y, int z, int layer, int radius) {
        int red = 0, green = 0, blue = 0;
        for (int row = z - radius; row <= z + radius; row++) {
            for (int column = x - radius; column <= x + radius; column++) {
                BiomeGenBase biome = world.getBiomeGenForCoords(column, row);
                int color = layer == 0 ? biome.getBiomeGrassColor(column, y, row) :
                        layer == 1 ? biome.getBiomeFoliageColor(column, y, row) : biome.waterColorMultiplier;
                red += color >> 16 & 255;
                green += color >> 8 & 255;
                blue += color & 255;
            }
        }
        int cells = (2 * radius + 1) * (2 * radius + 1);
        return red / cells << 16 | green / cells << 8 | blue / cells;
    }
}
