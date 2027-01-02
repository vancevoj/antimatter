package rip.antimatter.mesher;

import rip.antimatter.core.Config;
import rip.antimatter.core.Feature;
import rip.antimatter.early.HardwareDefaults;
import rip.antimatter.terrain.Land;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.init.Blocks;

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
        enabled = Feature.FAR_TERRAIN.on() && Feature.MESHER.on() && Land.enabled()
                && HardwareDefaults.farSimplified(Config.text(HardwareDefaults.FAR_TERRAIN_MODE_KEY, "auto"), HardwareDefaults.previewClass());
        threshold = enabled ? Math.max(32, distance * 32 / 3) : 0;
    }

    private static boolean[] coarse=new boolean[0];
    private static boolean simplify;
    public static void reset(int n) {
        coarse=new boolean[n];
        revision=-1;
        simplify=false;
    }

    private static double distance(WorldRenderer p, double x, double z) {
        double a = p.posX + 8 - x, b = p.posZ + 8 - z;
        return a * a + b * b;
    }

    public static void begin(WorldRenderer w, net.minecraft.entity.Entity view) {
        simplify=false;
        if (w.chunkIndex<0 || w.chunkIndex>=coarse.length) return;
        if (view!=null && threshold>0 && distance(w,view.posX,view.posZ)>threshold*threshold) simplify=true;
        coarse[w.chunkIndex]=simplify;
    }

    public static Block choose(Block b) {
        return simplify && plant(b) ? Blocks.air : b;
    }

    public static boolean differs(WorldRenderer w, double x, double z) {
        if (w.chunkIndex<0 || w.chunkIndex>=coarse.length || (w.skipRenderPass[0] && w.skipRenderPass[1])) return false;
        int reach = threshold;
        boolean old = coarse[w.chunkIndex];
        if (reach == 0) return old;
        reach += old ? -8 : 8;
        return old != (distance(w, x, z) > reach * reach);
    }

    public static boolean plant(Block b) {
        return b == Blocks.tallgrass || b == Blocks.red_flower || b == Blocks.yellow_flower
                || b == Blocks.deadbush || b == Blocks.brown_mushroom || b == Blocks.red_mushroom;
    }
}
