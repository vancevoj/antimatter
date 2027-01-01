package ee.vance.antimatter.entity;

import net.minecraft.client.renderer.block.model.*;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.util.EnumFacing;

import java.util.*;

/** What is known about the models of items. */
public final class Items {
    private static final Map<IBakedModel, Boolean> SOLID = Collections.synchronizedMap(new WeakHashMap<IBakedModel, Boolean>());
    private static final Map<TextureAtlasSprite, Boolean> SPRITES = Collections.synchronizedMap(new WeakHashMap<TextureAtlasSprite, Boolean>());

    private Items() {
    }

    /** Whether every pixel of the model is solid or empty, so blending makes no difference. */
    public static boolean solid(IBakedModel m) {
        Boolean b = SOLID.get(m);
        if (b == null) {
            boolean s = !m.isBuiltInRenderer() && solid(m.getQuads(null, null, 0));
            for (EnumFacing f : EnumFacing.values()) s = s && solid(m.getQuads(null, f, 0));
            SOLID.put(m, b = s);
        }
        return b;
    }

    private static boolean solid(List<BakedQuad> quads) {
        for (BakedQuad q : quads) if (q.getSprite() == null || !solid(q.getSprite())) return false;
        return true;
    }

    private static boolean solid(TextureAtlasSprite s) {
        Boolean b = SPRITES.get(s);
        if (b == null) {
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
