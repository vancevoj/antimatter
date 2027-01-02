package rip.antimatter.entity;

import net.minecraft.client.renderer.block.model.*;
import net.minecraft.client.resources.model.IBakedModel;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.util.EnumFacing;

import java.util.*;

/** What is known about the models of items. */
public final class Items {
    private static final Map<IBakedModel, Boolean> SOLID = Collections.synchronizedMap(new WeakHashMap<IBakedModel, Boolean>());
    private static final Map<TextureAtlasSprite, Boolean> SPRITES = Collections.synchronizedMap(new WeakHashMap<TextureAtlasSprite, Boolean>());

    private static final Map<String,Boolean> opaque=new java.util.concurrent.ConcurrentHashMap<>();
    public static void remember(TextureAtlasSprite icon) {
        if (icon.getFrameCount()!=1 || icon.hasAnimationMetadata()) return;
        SPRITES.remove(icon);
        opaque.put(icon.getIconName(),solid(icon));
        fixed.add(icon);
    }
    public static void clear() {
        SOLID.clear();
        SPRITES.clear();
        opaque.clear();
        fixed.clear();
    }

    private Items() {
    }

    /** Whether every pixel of the model is solid or empty, so blending makes no difference. */
    public static boolean solid(IBakedModel m) {
        Boolean b = SOLID.get(m);
        if (b == null) {
            boolean s = !m.isBuiltInRenderer() && solid(m.getGeneralQuads());
            for (EnumFacing f : EnumFacing.values()) s = s && solid(m.getFaceQuads(f));
            SOLID.put(m, b = s);
        }
        return b;
    }

    private static boolean solid(List<BakedQuad> quads) {
        for (BakedQuad q : quads) if (!staticSprite(q)) return false;
        return true;
    }

    private static final Set<TextureAtlasSprite> fixed = Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<>());

    /** These baked faces have no sprite field. Accept only UVs wholly inside one known, static sprite. */
    private static boolean staticSprite(BakedQuad q) {
        int[] v = q.getVertexData();
        if (q.getClass() != BakedQuad.class || v.length != 28) return false;
        float l = 1, t = 1, r = 0, b = 0;
        for (int i = 0; i < 28; i += 7) {
            float x = Float.intBitsToFloat(v[i + 4]), y = Float.intBitsToFloat(v[i + 5]);
            l = Math.min(l, x);
            r = Math.max(r, x);
            t = Math.min(t, y);
            b = Math.max(b, y);
        }
        for (TextureAtlasSprite sprite : fixed) {
            if (l >= sprite.getMinU() && r <= sprite.getMaxU() && t >= sprite.getMinV() && b <= sprite.getMaxV()
                    && !sprite.hasAnimationMetadata() && solid(sprite)) return true;
        }
        return false;
    }

    private static boolean solid(TextureAtlasSprite s) {
        Boolean b = SPRITES.get(s);
        if (b == null) {
            if (s.getFrameCount()==0 && !s.hasAnimationMetadata()) return Boolean.TRUE.equals(opaque.get(s.getIconName()));
            boolean ok = s.getFrameCount() > 0;
            for (int f = 0; ok && f < s.getFrameCount(); f++) {
                int[][] levels = s.getFrameTextureData(f);
                ok = levels != null && levels.length > 0 && levels[0] != null;
                if (ok) for (int p : levels[0]) {
                    int a = p >>> 24;
                    if (a != 0 && a != 255) { ok = false; break; }
                }
            }
            SPRITES.put(s, b = ok);
        }
        return b;
    }
}
