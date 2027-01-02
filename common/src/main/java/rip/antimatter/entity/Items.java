package rip.antimatter.entity;

import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.util.IIcon;
import net.minecraft.block.Block;
import net.minecraft.item.ItemStack;
import java.util.*;

/** Static sprites of plain block items, discarded on resource reload. */
public final class Items {
    private static final Map<TextureAtlasSprite, Boolean> SPRITES = Collections.synchronizedMap(new WeakHashMap<TextureAtlasSprite, Boolean>());

    private static final Map<String,Boolean> opaque=new java.util.concurrent.ConcurrentHashMap<>();
    public static void remember(TextureAtlasSprite icon) {
        if (icon.getFrameCount()!=1 || icon.hasAnimationMetadata()) return;
        SPRITES.remove(icon);
        opaque.put(icon.getIconName(),solid(icon));
    }
    public static void clear() {
        SPRITES.clear();
        opaque.clear();
    }

    private Items() {
    }

    public static boolean solid(ItemStack item) {
        Block block=Block.getBlockFromItem(item.getItem());
        if (block==null || block.getRenderType()!=0 || block.getRenderBlockPass()!=0
                || !block.isOpaqueCube() || !block.renderAsNormalBlock()
                || item.getItem().getColorFromItemStack(item,0)!=0xffffff) return false;
        for (int side=0;side<6;side++) {
            IIcon icon=block.getIcon(side,item.getMetadata());
            if (!(icon instanceof TextureAtlasSprite)) return false;
            TextureAtlasSprite tile=(TextureAtlasSprite)icon;
            if (tile.hasAnimationMetadata() || !solid(tile)) return false;
        }
        return true;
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
