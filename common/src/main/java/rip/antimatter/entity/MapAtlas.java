package rip.antimatter.entity;

import rip.antimatter.core.*;
import rip.antimatter.gl.GL;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import java.nio.IntBuffer;
import java.util.ArrayList;

/** Maps share one nearest-filtered texture for every eight cells. Vanilla keeps
 * its own texture for consumers outside the map renderer and for fallback. */
public final class MapAtlas {
    private static final int PAGE=1024;
    private static final ArrayList<ResourceLocation> pages=new ArrayList<>();
    private static int count;
    private static boolean verified;
    private static int generation;
    private final int home,x,y;
    private final ResourceLocation page;
    private boolean changed=true;
    private int left;

    public MapAtlas(TextureManager manager) {
        home=generation;
        int slot=count++;
        x=128*(slot&7);
        y=0;
        if (pages.size()<=slot/8) pages.add(manager.getDynamicTextureLocation("antimatter_maps",new DynamicTexture(PAGE,128)));
        page=pages.get(slot/8);
    }

    public void update() { changed=true; }
    public boolean current() { return home==generation; }
    public void bind(TextureManager manager,ResourceLocation fallback,int[] data) {
        left=0;
        if (!Feature.MAP_ATLAS.on() || !current() || data.length!=16384) {
            manager.bindTexture(fallback);
            return;
        }
        manager.bindTexture(page);
        if (changed) {
            GL.sync();
            TextureUtil.uploadTextureMipmap(new int[][]{data},128,128,x,y,false,false);
            if (!verified) {
                IntBuffer pixels=BufferUtils.createIntBuffer(PAGE*128);
                GL.glGetTexImage(GL11.GL_TEXTURE_2D,0,GL12.GL_BGRA,GL12.GL_UNSIGNED_INT_8_8_8_8_REV,pixels);
                for (int i=0;i<data.length;i++) {
                    if (pixels.get((y+(i>>7))*PAGE+x+(i&127))!=data[i]) {
                        Guard.off(Feature.MAP_ATLAS,"The uploaded map pixels differed");
                        manager.bindTexture(fallback);
                        return;
                    }
                }
                verified=true;
            }
            changed=false;
        }
        left=4;
    }
    public boolean cell() { if (left==0) return false; left--; return true; }
    public double u(double value) { return (x+128*value)/PAGE; }
    public double v(double value) { return value; }
    public static void clear(TextureManager manager) {
        for (ResourceLocation page:pages) manager.deleteTexture(page);
        pages.clear();
        generation++;
        count=0;
    }
}
