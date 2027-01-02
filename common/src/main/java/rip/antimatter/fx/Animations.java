package rip.antimatter.fx;

import rip.antimatter.core.*;
import rip.antimatter.gl.Atlas;
import rip.antimatter.terrain.Land;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.client.resources.data.AnimationMetadataSection;

import java.util.List;

/** Water, fire, portals and the other moving pictures: their clocks go on as always, but only what is on the screen is sent to the graphics card. */
public final class Animations implements Atlas.Owner {
    private static TextureMap map;
    private static List<TextureAtlasSprite> list;
    private static TextureAtlasSprite first; // another one after every reload
    private static int size;
    private static long skipped, refreshed;

    private Animations() {
    }

    /** TextureMap.updateAnimations of the block texture. False: the game does it. */
    public static boolean update(TextureMap m) {
        if (m.getTextureType() != 0 || !Feature.ANIMATIONS.on() || !Land.enabled()
                || !org.lwjgl.opengl.GLContext.getCapabilities().OpenGL15) return false;
        try {
            List<TextureAtlasSprite> l = m.listAnimatedSprites;
            if (l.isEmpty() || (m != map || l.size() != size || l.get(0) != first || !Atlas.watching()) && !watch(m)) return false;
            boolean menu = net.minecraft.client.Minecraft.getMinecraft().theWorld == null;
            boolean all = menu && !Feature.MENU_ANIMATIONS.on() || rip.antimatter.land.Land.closely();
            TextureUtil.bindTexture(m.getGlTextureId());
            for (int i = 0; i < list.size(); i++) {
                TextureAtlasSprite s = list.get(i);
                if (all || Atlas.seen(i) || s.getClass() != TextureAtlasSprite.class) { // the clock and the compass work out their picture themselves
                    s.updateAnimation();
                    Atlas.sent(i);
                } else if (step(s)) {
                    skipped++;
                    Atlas.late(i);
                }
            }
            Atlas.tick();
            return true;
        } catch (RuntimeException t) {
            Guard.fail(Feature.ANIMATIONS, "moving textures", t);
            return false;
        }
    }

    private static boolean watch(TextureMap m) {
        map = m;
        list = m.listAnimatedSprites;
        first = list.get(0);
        size = list.size();
        float[] p = new float[list.size() * 4];
        for (int i = 0; i < list.size(); i++) {
            TextureAtlasSprite s = list.get(i);
            p[i * 4] = s.getMinU();
            p[i * 4 + 1] = s.getMinV();
            p[i * 4 + 2] = s.getMaxU() - s.getMinU();
            p[i * 4 + 3] = s.getMaxV() - s.getMinV();
        }
        Atlas.watch(m.getGlTextureId(), p, new Animations());
        return Atlas.watching();
    }

    /** TextureAtlasSprite.updateAnimation without the sending. True: it shows something else now. */
    private static boolean step(TextureAtlasSprite s) {
        AnimationMetadataSection a = s.animationMetadata;
        s.tickCounter++;
        if (s.tickCounter < a.getFrameTimeSingle(s.frameCounter)) return false;
        int before = a.getFrameIndex(s.frameCounter), n = a.getFrameCount() == 0 ? s.getFrameCount() : a.getFrameCount();
        s.frameCounter = (s.frameCounter + 1) % n;
        s.tickCounter = 0;
        return before != a.getFrameIndex(s.frameCounter);
    }

    public static String stats() { return skipped + " deferred uploads, " + refreshed + " refreshed"; }

    @Override public void refresh(int i) {
        refreshed++;
        TextureAtlasSprite s = list.get(i);
        TextureUtil.bindTexture(map.getGlTextureId());
        AnimationMetadataSection a = s.animationMetadata;
        int f = a.getFrameIndex(s.frameCounter);
        if (f >= 0 && f < s.getFrameCount()) TextureUtil.uploadTextureMipmap(s.getFrameTextureData(f), s.width, s.height, s.originX, s.originY, false, false);
    }
}
