package rip.antimatter.mesher;

import rip.antimatter.core.Config;
import rip.antimatter.core.Feature;
import rip.antimatter.early.HardwareDefaults;
import rip.antimatter.terrain.Sections;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.chunk.CompiledChunk;
import net.minecraft.client.renderer.chunk.RenderChunk;
import net.minecraft.init.Blocks;
import net.minecraft.util.math.BlockPos;

/** Only simplify distant sections. Keep a band between detail levels so movement cannot churn the same sections. */
public final class Detail {
    private static volatile int threshold;
    private static long revision = -1;
    private static boolean enabled;
    private static int lastDistance;
    private Detail() {}

    public static void update(Minecraft mc) {
        int distance = mc.gameSettings.renderDistanceChunks;
        if (Config.revision() == revision && distance == lastDistance) return;
        revision = Config.revision();
        lastDistance = distance;
        enabled = Feature.FAR_TERRAIN.on() && Feature.MESHER.on() && Sections.on()
                && HardwareDefaults.farSimplified(Config.text(HardwareDefaults.FAR_TERRAIN_MODE_KEY, "auto"), HardwareDefaults.previewClass());
        threshold = enabled ? Math.max(32, distance * 32 / 3) : 0;
    }

    private static double distance(BlockPos p, double x, double z) {
        double a = p.getX() + 8 - x, b = p.getZ() + 8 - z;
        return a * a + b * b;
    }

    static boolean build(CompiledChunk made, BlockPos p, float x, float z) {
        int reach = threshold;
        if (reach == 0 || distance(p, x, z) <= reach * reach) return false;
        ((Sections.OnCompiled) made).am$mesh().coarse = true;
        return true;
    }

    public static boolean differs(RenderChunk section, double x, double z) {
        CompiledChunk compiled = section.compiledChunk;
        if (compiled == CompiledChunk.DUMMY || compiled.isEmpty()) return false;
        int reach = threshold;
        boolean coarse = ((Sections.OnCompiled) compiled).am$mesh().coarse;
        if (reach == 0) return coarse;
        reach += coarse ? -8 : 8;
        return coarse != (distance(section.getPosition(), x, z) > reach * reach);
    }

    static boolean omit(Region r, int i, Region.Traits t, int y) {
        Block b = t.state.getBlock();
        if (b == Blocks.TALLGRASS || b == Blocks.RED_FLOWER || b == Blocks.YELLOW_FLOWER
                || b == Blocks.DEADBUSH || b == Blocks.BROWN_MUSHROOM || b == Blocks.RED_MUSHROOM) return true;
        if (y > 55 || !r.dark(i) || b != Blocks.STONE && b != Blocks.GRAVEL && b != Blocks.DIRT) return false;
        for (int side : Region.AROUND) if (!r.dark(i + side)) return false;
        return true;
    }
}
