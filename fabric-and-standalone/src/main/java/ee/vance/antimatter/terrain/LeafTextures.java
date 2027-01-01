package ee.vance.antimatter.terrain;

import com.mojang.blaze3d.platform.NativeImage;
import ee.vance.antimatter.animtex.AnimTex;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.SpriteLoader.Preparations;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.metadata.animation.AnimationMetadataSection;
import net.minecraft.client.resources.metadata.animation.FrameSize;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceMetadata;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Create cutout variants once per atlas, then reuse the original face with translated UVs. */
public final class LeafTextures {
    private LeafTextures() {}

    private static volatile Map<TextureAtlasSprite, Variants> current = Map.of();

    public static Preparations prepare(TextureAtlas atlas, Preparations original) {
        if (!TextureAtlas.LOCATION_BLOCKS.equals(atlas.location())) return original;
        current = Map.of();
        if (Guard.blocked(Feature.LEAF_CULL) /* also while it is off: it can be switched on at any time */ || original.mipLevel() > 4) return original;
        Map<ResourceLocation, TextureAtlasSprite> extra = new HashMap<>();
        try {
            LeafFill.Space space = new LeafFill.Space(original.width(), original.height());
            // Measuring occupied atlas rectangles emits no vertices. Counting
            // this as a draw permanently wakes every animated block texture.
            AnimTex.baking(true);
            try {
                for (var entry : original.regions().values()) {
                    space.occupy(entry.getX(), entry.getY(), entry.contents().width(), entry.contents().height());
                }
            } finally {
                AnimTex.baking(false);
            }
            var variants = new IdentityHashMap<TextureAtlasSprite, Variants>();
            int budget = 256 * 1024;
            for (var source : original.regions().values()) {
                SpriteContents s = source.contents();
                if (!s.name().getPath().endsWith("_leaves") || s.getClass() != SpriteContents.class
                        || source.getClass() != TextureAtlasSprite.class || s.metadata().getSection(AnimationMetadataSection.SERIALIZER).isPresent()) continue;
                NativeImage image = s.antimatter$getOriginalImage();
                int side = s.width();
                if (side < 16 || side > 128 || side % 16 != 0 || side != s.height()
                        || image.getWidth() != side || image.getHeight() != side
                        || image.format() != NativeImage.Format.RGBA || side * side * 4 > budget) continue;
                int[] pixels = image.getPixelsRGBA();
                TextureAtlasSprite[] copies = new TextureAtlasSprite[4];
                for (int i = 0; i < copies.length; i++) {
                    var id = ResourceLocation.fromNamespaceAndPath("antimatter", "foliage/" + s.name().getNamespace() + "/" + s.name().getPath() + "/" + i);
                    if (original.regions().containsKey(id) || extra.containsKey(id)) continue;
                    int slot = space.take(side);
                    if (slot < 0) break;
                    var copy = make(id, pixels, side, i, original, space.x(slot), space.y(slot));
                    copies[i] = copy;
                    extra.put(id, copy);
                    budget -= side * side;
                }
                if (copies[0] != null) variants.put(source, new Variants(copies));
            }
            if (variants.isEmpty()) return original;
            var all = new HashMap<>(original.regions());
            all.putAll(extra);
            var result = new Preparations(original.width(), original.height(), original.mipLevel(),
                    original.missing(), all, original.readyForUpload());
            Log.info("Leaf culling: " + variants.size() + " textures, " + extra.size() + " variants in unused atlas space");
            current = variants;
            return result;
        } catch (Throwable error) {
            for (var copy : extra.values()) copy.contents().close();
            Guard.fail(Feature.LEAF_CULL, error);
            return original;
        }
    }

    private static TextureAtlasSprite make(ResourceLocation name, int[] pixels, int side, int variant,
                                            Preparations prep, int x, int y) {
        NativeImage dst = new NativeImage(side, side, false);
        SpriteContents contents = null;
        try {
            for (int v = 0; v < side; v++) for (int u = 0; u < side; u++) {
                dst.setPixelRGBA(u, v, LeafFill.pixel(pixels, side, u, v, variant));
            }
            contents = new SpriteContents(name, new FrameSize(side, side), dst, ResourceMetadata.EMPTY);
            contents.increaseMipLevel(prep.mipLevel());
            return new Copy(contents, prep, x, y);
        } catch (Throwable error) {
            if (contents == null) dst.close();
            else contents.close();
            throw error;
        }
    }

    private static final class Copy extends TextureAtlasSprite {
        Copy(SpriteContents contents, Preparations prep, int x, int y) {
            super(TextureAtlas.LOCATION_BLOCKS, contents, prep.width(), prep.height(), x, y);
        }
    }

    static BakedQuad select(BakedQuad face, int index) {
        if (index < 0 || face.getClass() != BakedQuad.class) return face;
        Variants variants = current.get(face.getSprite());
        if (variants == null) return face;
        var list = variants.faces.get(face);
        if (list == null) list = variants.faces.computeIfAbsent(face, variants::translate);
        return list[index];
    }

    private static final class Variants {
        final TextureAtlasSprite[] sprites;
        final ConcurrentHashMap<BakedQuad, BakedQuad[]> faces = new ConcurrentHashMap<>();
        Variants(TextureAtlasSprite[] sprites) { this.sprites = sprites; }

        BakedQuad[] translate(BakedQuad face) {
            BakedQuad[] result = new BakedQuad[sprites.length];
            TextureAtlasSprite from = face.getSprite();
            for (int i = 0; i < sprites.length; i++) {
                var to = sprites[i] == null ? sprites[0] : sprites[i];
                int[] v = face.getVertices().clone();
                for (int j = 0; j < v.length; j += 8) {
                    v[j+4] = Float.floatToRawIntBits(to.getU(from.getUOffset(Float.intBitsToFloat(v[j+4]))));
                    v[j+5] = Float.floatToRawIntBits(to.getV(from.getVOffset(Float.intBitsToFloat(v[j+5]))));
                }
                result[i] = new BakedQuad(v, face.getTintIndex(), face.getDirection(), to, face.isShade(), face.antimatter$hasAmbientOcclusion());
            }
            return result;
        }
    }
}
