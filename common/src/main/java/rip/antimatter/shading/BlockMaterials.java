package rip.antimatter.shading;

import java.util.Arrays;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;

/** Index the block atlas once per stitch. The old terrain format only sends UVs.
 * Never identify a sprite from another namespace just because the file name matches. */
public final class BlockMaterials {
    private final int width, height;
    private final byte[] ids;
    private final int pixelsX, pixelsY;
    private final java.util.Map<String, float[]> regions = new java.util.LinkedHashMap<>();

    public BlockMaterials(int w, int h) {
        pixelsX = w;
        pixelsY = h;
        width = Math.min(1024, w / 4);
        height = Math.min(1024, h / 4);
        ids = new byte[width * height];
    }

    public void register(TextureAtlasSprite sprite) {
        String name = sprite.getIconName();
        regions.put(name, new float[]{sprite.getMinU(), sprite.getMinV(), sprite.getMaxU(), sprite.getMaxV()});
        if (name.startsWith("minecraft:")) name = name.substring(10);
        if (name.startsWith("blocks/")) name = name.substring(7);
        if (name.indexOf(':') >= 0 || name.indexOf('/') >= 0) return;
        if (name.startsWith("leaves_") || name.endsWith("_leaves")) leaf(sprite);
        else if (name.equals("tallgrass") || name.equals("fern") || name.equals("deadbush")
                || name.startsWith("flower_") || name.startsWith("wheat_stage_")
                || name.startsWith("potatoes_stage_") || name.startsWith("carrots_stage_")
                || name.startsWith("beetroots_stage_")) mark(sprite, 3);
        else if (name.startsWith("double_plant_") || name.equals("reeds")
                || name.equals("vine") || name.equals("waterlily")) mark(sprite, 4);
        else if (name.equals("ice") || name.equals("ice_packed") || name.startsWith("frosted_ice_")) mark(sprite, 6);
        else if (name.equals("snow")) mark(sprite, 7);
        else if (name.equals("sand") || name.equals("red_sand") || name.startsWith("sandstone_")) mark(sprite, 8);
        else if (name.equals("lava_still") || name.equals("lava_flow")) mark(sprite, 11);
    }

    public void leaf(TextureAtlasSprite sprite) {
        mark(sprite, 2);
    }

    private void mark(TextureAtlasSprite sprite, int material) {
        int x = Math.round(sprite.getMinU() * width), end = Math.round(sprite.getMaxU() * width);
        int y = Math.round(sprite.getMinV() * height), stop = Math.round(sprite.getMaxV() * height);
        if (x < 0 || y < 0 || x >= end || end > width || stop > height) return;
        for (; y < stop; y++) Arrays.fill(ids, y * width + x, y * width + end, (byte)material);
    }

    public void publish() {
        Shaders.sprites(pixelsX, pixelsY, regions);
        Shaders.materials(width, height, ids);
    }
}
