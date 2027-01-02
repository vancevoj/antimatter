package rip.antimatter.entity;

import rip.antimatter.core.Feature;
import rip.antimatter.gl.GL;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.block.model.*;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.item.*;
import net.minecraft.util.*;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.*;
import java.nio.*;
import java.util.*;

/** Capture only the opaque pixels written by a plain block icon. Two complete
 * draws must match before using a cell. Never copy the slot background. */
public final class IconAtlas {
    private static final int PAGE=512;
    private static final IdentityHashMap<IBakedModel,Slot> known=new IdentityHashMap<>();
    private static final FloatBuffer matrix=BufferUtils.createFloatBuffer(16);
    private static final IntBuffer viewport=BufferUtils.createIntBuffer(16);
    private static final IntBuffer colors=BufferUtils.createIntBuffer(4096);
    private static final FloatBuffer before=BufferUtils.createFloatBuffer(4096),after=BufferUtils.createFloatBuffer(4096);
    private static ResourceLocation texture;
    private static int size,slots,hits,reads;
    private static Slot pending;
    private static int px,py;
    private static final class Slot {
        boolean reject,ready;
        int x,y;
        int[] first;
    }

    private static boolean plain(List<BakedQuad> quads) {
        for (BakedQuad q:quads) if (q.getClass()!=BakedQuad.class || q.hasTintIndex() || q.getSprite()==null
                || q.getSprite().getFrameCount()>1 || q.getSprite().hasAnimationMetadata()) return false;
        return true;
    }

    private static boolean aligned(int x,int y) {
        GL.glGetInteger(GL11.GL_VIEWPORT,viewport);
        GL.glGetFloat(GL11.GL_PROJECTION_MATRIX,matrix);
        int w=viewport.get(2),h=viewport.get(3);
        if (matrix.get(15)!=1 || matrix.get(1)!=0 || matrix.get(4)!=0 || w<=0 || h<=0) return false;
        float sx=w*matrix.get(0)*.5f,sy=-h*matrix.get(5)*.5f;
        int scale=Math.round(sx);
        if (scale<1 || scale>4 || Math.abs(sx-scale)>.0001 || Math.abs(sy-scale)>.0001) return false;
        float left=w*(matrix.get(12)+1)*.5f, top=h*(1-matrix.get(13))*.5f;
        GL.glGetFloat(GL11.GL_MODELVIEW_MATRIX,matrix);
        if (matrix.get(0)!=1 || matrix.get(5)!=1 || matrix.get(1)!=0 || matrix.get(4)!=0 || matrix.get(15)!=1) return false;
        left+=scale*(x+matrix.get(12));
        top+=scale*(y+matrix.get(13));
        if (Math.abs(left-Math.round(left))>.01 || Math.abs(top-Math.round(top))>.01
                || left<0 || top<0 || left+16*scale>w+.01 || top+16*scale>h+.01) return false;
        if (size!=16*scale) { clear(); size=16*scale; }
        px=viewport.get(0)+Math.round(left);
        py=viewport.get(1)+h-Math.round(top)-size;
        return true;
    }

    public static boolean draw(ItemStack stack,IBakedModel model,int x,int y,float z) {
        pending=null;
        if (!Feature.GUI_ATLAS.on() || !Feature.GL.on() || !Feature.HUD_BATCH.on() || !Feature.BATCH.on()
                || !rip.antimatter.bench.Edition.standard() || stack.isEmpty() || !(stack.getItem() instanceof ItemBlock)
                || stack.hasTagCompound() || stack.hasEffect() || model.isBuiltInRenderer() || !aligned(x,y)) return false;
        Slot slot=known.get(model);
        if (slot==null) {
            if (known.size()>=512 || slots>=(PAGE/size)*(PAGE/size)) return false;
            slot=new Slot();
            known.put(model,slot);
            slot.reject=!Items.solid(model) || !plain(model.getQuads(null,null,0));
            for (EnumFacing face:EnumFacing.values()) if (!plain(model.getQuads(null,face,0))) slot.reject=true;
        }
        if (slot.reject) return false;
        if (!slot.ready) {
            GL.sync();
            if (!GL11.glIsEnabled(GL11.GL_DEPTH_TEST) || !GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK)
                    || GL11.glIsEnabled(GL11.GL_SCISSOR_TEST) || GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM)!=0) return false;
            GL11.glReadPixels(px,py,size,size,GL11.GL_DEPTH_COMPONENT,GL11.GL_FLOAT,before);
            pending=slot;
            return false;
        }
        TextureManager manager=Minecraft.getMinecraft().getTextureManager();
        manager.bindTexture(texture);
        GlStateManager.enableAlpha();
        GlStateManager.alphaFunc(GL11.GL_GREATER,.1f);
        GlStateManager.enableBlend();
        GlStateManager.blendFunc(GL11.GL_SRC_ALPHA,GL11.GL_ONE_MINUS_SRC_ALPHA);
        GlStateManager.color(1,1,1,1);
        GlStateManager.disableLighting();
        boolean ok=GL.sprite(x,y,16,16,100+z,slot.x/(float)PAGE,(slot.y+size)/(float)PAGE,
                (slot.x+size)/(float)PAGE,slot.y/(float)PAGE);
        GlStateManager.disableAlpha();
        GlStateManager.disableRescaleNormal();
        manager.bindTexture(TextureMap.LOCATION_BLOCKS_TEXTURE);
        if (ok) hits++;
        return ok;
    }

    public static void after() {
        Slot slot=pending;
        if (slot==null) return;
        pending=null;
        GL.sync();
        GL11.glReadPixels(px,py,size,size,GL11.GL_DEPTH_COMPONENT,GL11.GL_FLOAT,after);
        GL11.glReadPixels(px,py,size,size,GL12.GL_BGRA,GL12.GL_UNSIGNED_INT_8_8_8_8_REV,colors);
        reads++;
        int[] data=new int[size*size];
        int drawn=0;
        for (int i=0;i<data.length;i++) {
            if (before.get(i)==after.get(i)) continue;
            int color=colors.get(i);
            if ((color>>>24)!=255) { slot.reject=true; return; }
            data[i]=color;
            drawn++;
        }
        if (drawn==0) { slot.reject=true; return; }
        if (slot.first==null) { slot.first=data; return; }
        slot.reject=!Arrays.equals(data,slot.first);
        slot.first=null;
        if (slot.reject || slots>=(PAGE/size)*(PAGE/size)) return;
        TextureManager manager=Minecraft.getMinecraft().getTextureManager();
        if (texture==null) texture=manager.getDynamicTextureLocation("antimatter_icons",new DynamicTexture(PAGE,PAGE));
        slot.x=slots%(PAGE/size)*size;
        slot.y=slots/(PAGE/size)*size;
        slots++;
        manager.bindTexture(texture);
        GL.sync();
        TextureUtil.uploadTextureMipmap(new int[][]{data},size,size,slot.x,slot.y,false,false);
        manager.bindTexture(TextureMap.LOCATION_BLOCKS_TEXTURE);
        slot.ready=true;
    }

    public static String report() { return slots+" icons, "+reads+" captures, "+hits+" hits"; }
    public static void clear() {
        if (texture!=null) Minecraft.getMinecraft().getTextureManager().deleteTexture(texture);
        known.clear(); texture=null; slots=0; pending=null;
    }
}
