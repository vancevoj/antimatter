package rip.antimatter.land;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.util.BlockPos;
import net.minecraft.world.biome.BiomeGenBase;

import java.util.IdentityHashMap;

/** Block colours are local to a worker. No block or biome operation asks the active world for a chunk. */
final class LandWorld {
    private final IdentityHashMap<IBlockState, Paint> colors = new IdentityHashMap<>();
    private static volatile double grassLight = .58, leafLight = .42;

    // These versions tint an already blue sprite. Average the player's actual
    // animation once on the render thread. Workers only read the resulting color.
    static volatile int still = 0xb32f43f4;

    private static int waterPicture(Minecraft mc) {
        try {
            TextureAtlasSprite icon = mc.getTextureMapBlocks().getAtlasSprite("minecraft:blocks/water_still");
            if (icon == null || icon.getFrameCount() == 0) return 0xb32f43f4;
            long r = 0, g = 0, b = 0, a = 0, count = 0;
            int frames = icon.getFrameCount();
            for (int step = 0; step < Math.min(16, frames); step++) {
                int[][] levels = icon.getFrameTextureData(step * frames / Math.min(frames, 16));
                if (levels == null || levels.length == 0 || levels[0] == null) continue;
                int[] colors = levels[0];
                for (int i = 0; i < colors.length; i += Math.max(1, colors.length / 1024)) {
                    int color = colors[i], alpha = color >>> 24;
                    r += (color >> 16 & 255) * alpha;
                    g += (color >> 8 & 255) * alpha;
                    b += (color & 255) * alpha;
                    a += alpha;
                    count++;
                }
            }
            if (count > 0 && a == 0) return 0;
            if (a > 0) return (int) ((a / count) << 24 | (r / a) << 16 | (g / a) << 8 | b / a);
        } catch (RuntimeException ignored) {
            // The atlas can discard its CPU copy after upload.
        }
        return 0xb32f43f4;
    }

    /** The biome supplies a tint. Its brightness still comes from the player's own textures. */
    static void sample(Minecraft mc) {
        still = waterPicture(mc);
        grassLight = brightness(mc, "grass_top", .58);
        leafLight = brightness(mc, "leaves_oak", .42);
    }

    static int tint(int rgb) {
        double scale = 1.0 / Math.max(.05, grassLight);
        return Math.min(255, (int) Math.round((rgb >> 16 & 255) * scale)) << 16
                | Math.min(255, (int) Math.round((rgb >> 8 & 255) * scale)) << 8
                | Math.min(255, (int) Math.round((rgb & 255) * scale));
    }

    private static double brightness(Minecraft mc, String name, double fallback) {
        try {
            TextureAtlasSprite icon = mc.getTextureMapBlocks().getAtlasSprite("minecraft:blocks/" + name);
            if (icon == null || icon.getFrameCount() == 0) return fallback;
            long sum = 0, count = 0;
            for (int color : icon.getFrameTextureData(0)[0]) if (color >>> 24 >= 128) {
                sum += (color >> 16 & 255) + (color >> 8 & 255) + (color & 255);
                count++;
            }
            return count > 0 ? sum / (count * 765.0) : fallback;
        } catch (RuntimeException unreadable) { return fallback; }
    }

    static int foliage(BiomeGenBase biome, int x, int z, int kind) {
        int color = kind == LandTree.SPRUCE ? 0x619961 : kind == LandTree.BIRCH ? 0x80a755
                : biome.getFoliageColorAtPos(new BlockPos(x, 64, z));
        return LandPaint.scale(color, leafLight);
    }

    static int water(BiomeGenBase biome) {
        int tint = biome.waterColorMultiplier;
        return tint & 0xffffff;
    }

    static final class Paint {
        static final int SMALL = 1, WATER = 2, LEAVES = 3, TRUNK = 4, SOLID = 5;
        private final int kind, tree, rgb;
        private final boolean grass;
        Paint(int kind, int tree, int rgb, boolean grass) {
            this.kind = kind;
            this.tree = tree;
            this.rgb = rgb;
            this.grass = grass;
        }
        int kind() { return kind; }
        int tree() { return tree; }
        boolean grassy() { return grass; }
        int colour(BiomeGenBase biome, int x, int z) {
            if (grass) return LandPaint.scale(biome.getGrassColorAtPos(new BlockPos(x, 64, z)), grassLight);
            if (kind == LEAVES) return LandPaint.scale(tree == 1 ? 0x619961 : tree == 2 ? 0x80a755
                    : biome.getFoliageColorAtPos(new BlockPos(x, 64, z)), leafLight);
            return rgb;
        }
    }

    Paint paint(IBlockState state) {
        Paint known = colors.get(state);
        if (known != null) return known;
        Block b = state.getBlock();
        Material mat = state.getBlock().getMaterial();
        int kind = mat == Material.water ? Paint.WATER : mat == Material.leaves ? Paint.LEAVES
                : b == Blocks.log || b == Blocks.log2 ? Paint.TRUNK
                : mat == Material.air || mat == Material.plants || mat == Material.vine || mat == Material.fire
                || mat == Material.circuits || mat == Material.web ? Paint.SMALL : Paint.SOLID;
        int rgb = 0x807f7d, tree = 0;
        if (kind == Paint.LEAVES || kind == Paint.TRUNK) {
            tree = (b == Blocks.leaves2 || b == Blocks.log2 ? 4 : 0) + (b.getMetaFromState(state) & 3);
            rgb = LandTree.BARK[tree];
        } else if (mat == Material.snow || mat == Material.craftedSnow) rgb = LandPaint.SNOW;
        else if (mat == Material.lava) rgb = 0xf57812;
        else if (kind == Paint.SOLID && b != Blocks.grass && LandPalette.of(Block.blockRegistry.getNameForObject(b).getResourcePath(), b.getMetaFromState(state)) >= 0) rgb = LandPalette.of(Block.blockRegistry.getNameForObject(b).getResourcePath(), b.getMetaFromState(state));
        else if (kind == Paint.SOLID) {
            try {
                int map = state.getBlock().getMapColor(state).colorValue;
                if (map != 0) rgb = map;
            } catch (RuntimeException ignored) {
                // Some modded blocks need a world to determine their map colour.
            }
        }
        Paint result = new Paint(kind, tree, rgb, b == Blocks.grass);
        colors.put(state, result);
        return result;
    }
}
