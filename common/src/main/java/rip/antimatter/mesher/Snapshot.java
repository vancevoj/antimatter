package rip.antimatter.mesher;

import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.init.Blocks;
import net.minecraft.util.IIcon;
import net.minecraft.world.ChunkCache;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;

/** Render thread only. Accept ordinary, uncolored cubes with the same icon on all sides.
 * The border supplies light and opacity only. No block numbers or biome lookups on a worker. */
public final class Snapshot {
    private Snapshot() { }

    private static boolean plain(Block b) {
        return b == Blocks.stone || b == Blocks.dirt || b == Blocks.bedrock || b == Blocks.gravel
                || b == Blocks.sand || b == Blocks.coal_ore || b == Blocks.iron_ore || b == Blocks.gold_ore
                || b == Blocks.diamond_ore || b == Blocks.lapis_ore || b == Blocks.emerald_ore
                || b == Blocks.redstone_ore || b == Blocks.netherrack || b == Blocks.end_stone
                || b == Blocks.obsidian || b == Blocks.cobblestone || b == Blocks.mossy_cobblestone;
    }

    public static boolean capture(WorldRenderer w, CubeMesh work) {
        if (w.worldObj == null || w.posY < 0 || w.posY >= 256 || !w.tileEntityRenderers.isEmpty()) return false;
        int x0 = w.posX, y0 = w.posY, z0 = w.posZ;
        if (rip.antimatter.terrain.WaterCache.edge(w.worldObj, x0, y0, z0)) return false;
        ExtendedBlockStorage[] sections = w.worldObj.getChunkFromBlockCoords(x0, z0).getBlockStorageArray();
        ExtendedBlockStorage section = sections[y0 >> 4];
        if (section == null || section.isEmpty()) return false;
        // Reject mixed sections before asking for light or building a cache of neighbors.
        Block[] cells = Snapshots.cells(section);
        work.blocks = 0;
        for (int k = 0; k < 4096; k++) {
            Block b = cells == null ? section.getBlockByExtId(k & 15, k >> 8, k >> 4 & 15) : cells[k];
            if (b == Blocks.air) continue;
            if (!plain(b) || section.getExtBlockMetadata(k & 15, k >> 8, k >> 4 & 15) != 0) return false;
            work.sources[work.blocks++] = k;
        }
        if (work.blocks == 0) return false;
        work.sides.clear();
        work.smooth = Minecraft.isAmbientOcclusionEnabled();
        ChunkCache cache = new ChunkCache(w.worldObj, x0 - 2, y0 - 2, z0 - 2, x0 + 17, y0 + 17, z0 + 17, 1);
        if (cache.extendedLevelsInChunkCache()) return false;
        int at = 0;
        for (int y = -2; y < 18; y++) for (int z = -2; z < 18; z++) for (int x = -2; x < 18; x++) {
            Block b = cache.getBlock(x0 + x, y0 + y, z0 + z);
            float ao = b.getAmbientOcclusionLightValue();
            if (ao != 1f && ao != .2f) return false;
            work.shape[at++] = (byte)((b.isOpaqueCube() ? CubeMesh.OPAQUE : 0)
                    | (b.isTranslucent() ? CubeMesh.TRANSLUCENT : 0) | (ao == .2f ? CubeMesh.DARK : 0));
        }
        // Record light only where a visible face may sample it. The second ring is needed
        // solely for deciding whether the two side blocks cover a corner.
        java.util.Arrays.fill(work.light, -1);
        int visible = 0;
        for (int i = 0; i < work.blocks; i++) {
            int k = work.sources[i], x = k & 15, y = k >> 8, z = k >> 4 & 15;
            int p = CubeMesh.cell(x, y, z);
            work.sides.solid(x, y, z);
            boolean exposed = false;
            for (int side = 0; side < 6; side++) {
                int f = p + CubeMesh.STEP[side];
                if ((work.shape[f] & CubeMesh.OPAQUE) != 0) continue;
                exposed = true;
                light(work, cache, f, x0, y0, z0);
                if (!work.smooth) continue;
                int a = side < 4 ? CubeMesh.X : CubeMesh.Z, b = side < 2 ? CubeMesh.Z : CubeMesh.Y;
                for (int u = -a; u <= a; u += a + a) {
                    light(work, cache, f + u, x0, y0, z0);
                    light(work, cache, f + u - b, x0, y0, z0);
                    light(work, cache, f + u + b, x0, y0, z0);
                }
                light(work, cache, f - b, x0, y0, z0);
                light(work, cache, f + b, x0, y0, z0);
            }
            if (!exposed) continue;
            work.sources[visible++] = k;
            Block block = cells == null ? section.getBlockByExtId(x, y, z) : cells[k];
            IIcon icon = block.getIcon(0, 0);
            if (icon == null) return false;
            int j = k * 4;
            work.uv[j] = Float.floatToRawIntBits(icon.getInterpolatedU(0));
            work.uv[j + 1] = Float.floatToRawIntBits(icon.getInterpolatedU(16));
            work.uv[j + 2] = Float.floatToRawIntBits(icon.getInterpolatedV(0));
            work.uv[j + 3] = Float.floatToRawIntBits(icon.getInterpolatedV(16));
        }
        work.blocks = visible;
        return true;
    }

    private static void light(CubeMesh m, ChunkCache world, int p, int x, int y, int z) {
        if (m.light[p] < 0)
            m.light[p] = Blocks.stone.getMixedBrightnessForBlock(world, x + p % 20 - 2,
                    y + p / CubeMesh.Y - 2, z + (p / CubeMesh.Z) % 20 - 2);
    }
}
