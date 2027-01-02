package rip.antimatter.modern;

import net.minecraft.client.renderer.texture.TextureAtlasSprite;

import java.util.List;

/** Where in the block atlas the moving textures lie, in squares of 8 by 8 pixels. Made anew with the atlas. */
public final class MovingTextures {
    private static final int SQUARE = 8;
    private final long[] bits;
    private final int width, height;
    private final float perU, perV;

    private MovingTextures(int atlasWidth, int atlasHeight) {
        width = (atlasWidth + SQUARE - 1) / SQUARE;
        height = (atlasHeight + SQUARE - 1) / SQUARE;
        perU = atlasWidth / (float) SQUARE;
        perV = atlasHeight / (float) SQUARE;
        bits = new long[(width * height + 63) / 64];
    }

    public static void of(List<TextureAtlasSprite> sprites, int atlasWidth, int atlasHeight) {
        MovingTextures m = new MovingTextures(atlasWidth, atlasHeight);
        for (TextureAtlasSprite s : sprites) {
            if (!s.isAnimated()) continue;
            int x0 = Math.round(s.getU0() * atlasWidth), y0 = Math.round(s.getV0() * atlasHeight);
            int x1 = (x0 + s.contents().width() - 1) / SQUARE, y1 = (y0 + s.contents().height() - 1) / SQUARE;
            for (int y = y0 / SQUARE; y <= y1; y++) for (int x = x0 / SQUARE; x <= x1; x++) {
                int i = y * m.width + x;
                m.bits[i >> 6] |= 1L << i;
            }
        }
    }
}
