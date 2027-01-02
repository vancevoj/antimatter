package rip.antimatter.terrain;

import rip.antimatter.core.Feature;
import rip.antimatter.core.Guard;
import rip.antimatter.core.Log;
import rip.antimatter.shading.BlockMaterials;
import rip.antimatter.shading.Shaders;
import java.util.*;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureUtil;

/** Reserve empty mip-aligned tiles only. The atlas keeps its size and original sprite coordinates. */
public final class LeafTextures {
    private final int width, height;
    private final LeafFill.Space space;
    private BlockMaterials materials;
    private int variants, budget = 256 * 1024;
    private final Map<TextureAtlasSprite, TextureAtlasSprite[]> leaves = new IdentityHashMap<>();
    private static volatile LeafTextures current;
    static LeafTextures current() { return current; }

    public static LeafTextures prepare(int width, int height, List<TextureAtlasSprite> sprites) {
        current = null;
        Shaders.materials(0, 0, null);
        if (width < 16 || height < 16 || width % 16 != 0 || height % 16 != 0 || Guard.blocked(Feature.LEAF_CULL)) return null;
        return new LeafTextures(width, height, sprites);
    }

    private LeafTextures(int width, int height, List<TextureAtlasSprite> sprites) {
        this.width = width;
        this.height = height;
        space = new LeafFill.Space(width, height);
        if (Shaders.installed()) materials = new BlockMaterials(width, height);
        for (TextureAtlasSprite sprite : sprites) {
            if (materials != null) materials.register(sprite);
            int w = sprite.getIconWidth(), h = sprite.getIconHeight();
            boolean rotated = ((rip.antimatter.early.AtlasFiles.Rotation) sprite).am$rotated();
            space.occupy(sprite.getOriginX(), sprite.getOriginY(), rotated ? h : w, rotated ? w : h);
        }
    }

    /** The oldest client releases its pixels immediately after the original upload. */
    public void upload(TextureAtlasSprite sprite, int[][] mip) {
        if (sprite.getClass() != TextureAtlasSprite.class || sprite.hasAnimationMetadata()
                || mip == null || mip.length == 0 || mip.length > 5 || mip[0] == null) return;
        String name = sprite.getIconName();
        String file = name.substring(Math.max(name.lastIndexOf(':'), name.lastIndexOf('/')) + 1);
        if (!(file.startsWith("leaves_") || file.endsWith("_leaves")) || file.endsWith("_opaque")) return;
        int tile = sprite.getIconWidth();
        int side = Math.round((sprite.getMaxU() - sprite.getMinU()) * width);
        int border = (tile - side) / 2;
        if (tile != sprite.getIconHeight() || tile * tile != mip[0].length || side < 16 || side > 128
                || side % 16 != 0 || (border != 0 && border != 8) || tile * tile * 4 > budget) return;
        try {
            int[] source = mip[0];
            if (border != 0) {
                source = new int[side * side];
                for (int y = 0; y < side; y++)
                    System.arraycopy(mip[0], (y + border) * tile + border, source, y * side, side);
            }
            TextureAtlasSprite[] copies = new TextureAtlasSprite[4];
            for (int variant = 0; variant < copies.length; variant++) {
                int place = space.take(tile);
                if (place < 0) break;
                int x = space.x(place), y = space.y(place);
                int[][] levels = new int[mip.length][];
                int[] pixels = levels[0] = new int[tile * tile];
                for (int v = 0; v < tile; v++) for (int u = 0; u < tile; u++) {
                    pixels[v * tile + u] = LeafFill.pixel(source, side, (u + side - border) % side,
                            (v + side - border) % side, variant);
                }
                TextureUtil.uploadTextureMipmap(TextureUtil.generateMipmapData(mip.length - 1, tile, levels),
                        tile, tile, x, y, false, false);
                copies[variant] = new Tile("antimatter:foliage/" + name + "/" + variant, width, height,
                        x + border, y + border, side);
                budget -= tile * tile;
                variants++;
            }
            if (copies[0] != null) leaves.put(sprite, copies);
        } catch (RuntimeException | LinkageError failure) {
            Guard.fail(Feature.LEAF_CULL, "prepare leaf textures", failure);
        }
    }

    public void publish() {
        if (materials != null) {
            for (TextureAtlasSprite[] variants : leaves.values())
                for (TextureAtlasSprite sprite : variants) if (sprite != null) materials.leaf(sprite);
            materials.publish();
            materials = null;
        }
        current = this;
        Log.info("Leaf culling: " + leaves.size() + " textures, " + variants + " variants in unused atlas space");
    }

    private static final class Tile extends TextureAtlasSprite {
        Tile(String name, int w, int h, int x, int y, int side) {
            super(name);
            setIconWidth(side);
            setIconHeight(side);
            initSprite(w, h, x, y, false);
        }
    }

    TextureAtlasSprite copy(TextureAtlasSprite sprite, int variant) {
        TextureAtlasSprite[] copies = leaves.get(sprite);
        if (copies == null || variant < 0) return sprite;
        return copies[variant] == null ? copies[0] : copies[variant];
    }

    public static int mask(net.minecraft.world.IBlockAccess view, int x, int y, int z) {
        if (view == null || !Feature.LEAF_CULL.on() || current == null) return 0;
        int mask = 0;
        if (view.getBlock(x, y - 1, z) instanceof net.minecraft.block.BlockLeaves) mask |= 1;
        if (view.getBlock(x, y + 1, z) instanceof net.minecraft.block.BlockLeaves) mask |= 2;
        if (view.getBlock(x, y, z - 1) instanceof net.minecraft.block.BlockLeaves) mask |= 4;
        if (view.getBlock(x, y, z + 1) instanceof net.minecraft.block.BlockLeaves) mask |= 8;
        if (view.getBlock(x - 1, y, z) instanceof net.minecraft.block.BlockLeaves) mask |= 16;
        if (view.getBlock(x + 1, y, z) instanceof net.minecraft.block.BlockLeaves) mask |= 32;
        return mask;
    }

    public static net.minecraft.util.IIcon select(net.minecraft.util.IIcon icon, int mask, int side, int x, int y, int z) {
        LeafTextures atlas = current;
        if (atlas == null || !(icon instanceof TextureAtlasSprite) || side < 0 || side > 5) return icon;
        return atlas.copy((TextureAtlasSprite) icon, LeafFill.variant(mask, side, x, y, z));
    }
}
