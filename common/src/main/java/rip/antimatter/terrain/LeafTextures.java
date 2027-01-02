package rip.antimatter.terrain;

import com.mojang.blaze3d.platform.NativeImage;
import rip.antimatter.core.Feature;
import rip.antimatter.core.Guard;
import rip.antimatter.core.Log;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.metadata.animation.FrameSize;
import net.minecraft.client.resources.metadata.texture.TextureMetadataSection;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Leaf textures with some of their gaps filled by darker leaves behind (LeafFill). They get places of the block atlas
 * that stayed empty when the game had found one for everything: no other texture moves and the atlas never grows. Added
 * before the smaller pictures for far away are made, so they are made, bordered and sent like all others.
 */
public final class LeafTextures {
    private static final int VARIANTS = LeafCulling.VARIANTS, BUDGET = 256 * 1024;

    private LeafTextures() {
    }

    /** @param sprites everything in the finished atlas, by name; the new ones are added to it */
    public static void add(Identifier atlas, Map<Identifier, TextureAtlasSprite> sprites, int width, int height, int mipLevels) {
        if (Guard.blocked(Feature.LEAF_CULL) || !TextureAtlas.LOCATION_BLOCKS.equals(atlas) || mipLevels > 4) return;
        List<TextureAtlasSprite> kinds = new ArrayList<>(), made = new ArrayList<>();
        try {
            LeafFill.Space space = new LeafFill.Space(width, height);
            for (TextureAtlasSprite s : sprites.values()) {
                int border = 2 * s.padding;
                space.occupy(s.getX(), s.getY(), s.contents().width() + border, s.contents().height() + border);
                if (fits(s)) kinds.add(s);
            }
            kinds.sort(Comparator.comparing(s -> s.contents().name()));
            TextureAtlasSprite[][] filled = new TextureAtlasSprite[kinds.size()][];
            int budget = BUDGET;
            // every kind gets its first one before any gets a second
            for (int variant = 0; variant < VARIANTS; variant++) {
                for (int k = 0; k < filled.length; k++) {
                    TextureAtlasSprite s = kinds.get(k);
                    int side = s.contents().width(), area = side + 2 * s.padding + 15 & ~15;
                    if (side * side > budget || sprites.containsKey(name(s.contents(), variant))) continue;
                    int at = space.take(area);
                    if (at < 0) continue;
                    TextureAtlasSprite c = new TextureAtlasSprite(atlas, picture(s.contents(), variant), width, height, space.x(at), space.y(at), s.padding);
                    made.add(c);
                    budget -= side * side;
                    if (filled[k] == null) Arrays.fill(filled[k] = new TextureAtlasSprite[VARIANTS], c);
                    filled[k][variant] = c;
                }
            }
            int with = 0;
            for (int k = 0; k < filled.length; k++) if ((kinds.get(k).antimatter$filled = filled[k]) != null) with++;
            for (TextureAtlasSprite c : made) sprites.put(c.contents().name(), c);
            Log.info("Leaf culling: " + with + " of " + kinds.size() + " leaf textures with filled gaps, " + made.size() + " pictures in unused places of the " + width + " by " + height + " atlas");
        } catch (Throwable t) {
            for (TextureAtlasSprite s : kinds) s.antimatter$filled = null;
            for (TextureAtlasSprite c : made) {
                sprites.remove(c.contents().name(), c);
                c.close();
            }
            Guard.fail(Feature.LEAF_CULL, t);
        }
    }

    /** Still, square, with holes, of a size a pack may have. */
    private static boolean fits(TextureAtlasSprite sprite) {
        SpriteContents s = sprite.contents();
        if (s.getClass() != SpriteContents.class || !s.name().getPath().endsWith("_leaves") || s.isAnimated() || opaque(s.originalImage)) return false;
        int side = s.width();
        NativeImage image = s.originalImage;
        return side >= 16 && side <= 128 && side % 16 == 0 && side == s.height() && image.getWidth() == side && image.getHeight() == side && image.format() == NativeImage.Format.RGBA;
    }

    private static boolean opaque(NativeImage image) {
        for (int y = 0; y < image.getHeight(); y++) for (int x = 0; x < image.getWidth(); x++) if (image.getPixel(x, y) >>> 24 == 0) return false;
        return true;
    }

    private static Identifier name(SpriteContents s, int variant) {
        return Identifier.fromNamespaceAndPath("antimatter", "foliage/" + s.name().getNamespace() + "/" + s.name().getPath() + "/" + variant);
    }

    private static SpriteContents picture(SpriteContents s, int variant) {
        int side = s.width();
        int[] pixels = s.originalImage.getPixelsABGR();
        NativeImage image = new NativeImage(side, side, false);
        try {
            for (int y = 0; y < side; y++) for (int x = 0; x < side; x++) image.setPixelABGR(x, y, LeafFill.pixel(pixels, side, x, y, variant));
            return new SpriteContents(name(s, variant), new FrameSize(side, side), image, Optional.empty(), s.additionalMetadata,
                    Optional.of(new TextureMetadataSection(false, false, s.mipmapStrategy, s.alphaCutoffBias)));
        } catch (Throwable t) {
            image.close();
            throw t;
        }
    }
}
