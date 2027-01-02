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
import net.minecraft.util.BlockPos;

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

    public static boolean simplified(CompiledChunk made) {
        return threshold > 0 && made instanceof Sections.OnCompiled && ((Sections.OnCompiled) made).am$mesh().coarse;
    }

    public static boolean build(CompiledChunk made, BlockPos p, float x, float z) {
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

    public static boolean plant(Block b) {
        return b == Blocks.tallgrass || b == Blocks.red_flower || b == Blocks.yellow_flower
                || b == Blocks.deadbush || b == Blocks.brown_mushroom || b == Blocks.red_mushroom;
    }
}
