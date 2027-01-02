package rip.antimatter.frame;

import rip.antimatter.core.Feature;
import rip.antimatter.core.Guard;
import rip.antimatter.loop.Direct;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.shader.Framebuffer;
import net.minecraft.util.text.*;
import net.minecraft.util.text.event.ClickEvent;
import org.lwjgl.opengl.*;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;
import javax.imageio.ImageIO;
import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL15.*;
import static org.lwjgl.opengl.GL21.*;
import static org.lwjgl.opengl.GL32.*;

/** F2 and save icons. The render thread never waits for a transfer or for PNG compression. */
public final class Pictures {
    private static final Queue<Pictures> pending = new ArrayDeque<>();
    private static final ExecutorService writer = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r,"Antimatter images");
        t.setDaemon(true); return t;
    });
    private static int busy;
    private static File icon;
    private final int w,h;
    private final File save;
    private File file;
    private int buffer;
    private GLSync fence;

    private Pictures(Minecraft mc, File save) {
        this.save = save;
        this.w = mc.displayWidth;
        this.h = mc.displayHeight;
    }

    public static boolean offer(Minecraft mc, File save) {
        if (!Feature.SHOT_WORK.on() || !GLContext.getCapabilities().OpenGL32 || busy >= 3) return false;
        if (save != null && save.equals(icon)) return true;
        Framebuffer fb = mc.getFramebuffer();
        if (fb == null || mc.displayWidth != fb.framebufferTextureWidth || mc.displayHeight != fb.framebufferTextureHeight)
            return false;
        Pictures p = new Pictures(mc, save);
        try {
            p.start(fb);
            pending.add(p);
            if (save != null) icon = save;
            busy++;
            return true;
        } catch (RuntimeException e) {
            p.close();
            Guard.fail(Feature.SHOT_WORK,"start",e);
            return false;
        }
    }

    private void start(Framebuffer fb) {
        int binding = glGetInteger(GL_PIXEL_PACK_BUFFER_BINDING);
        int texture = glGetInteger(GL_TEXTURE_BINDING_2D);
        int read = glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int alignment = glGetInteger(GL_PACK_ALIGNMENT);
        try {
            buffer = glGenBuffers();
            glBindBuffer(GL_PIXEL_PACK_BUFFER,buffer);
            glBufferData(GL_PIXEL_PACK_BUFFER,(long) w*h*4,GL_STREAM_READ);
            glPixelStorei(GL_PACK_ALIGNMENT,1);
            if (!Direct.displayed(fb) && OpenGlHelper.isFramebufferEnabled()) {
                glBindTexture(GL_TEXTURE_2D,fb.framebufferTexture);
                glGetTexImage(GL_TEXTURE_2D,0,GL12.GL_BGRA,GL12.GL_UNSIGNED_INT_8_8_8_8_REV,0L);
            } else {
                GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER,0);
                int before = glGetInteger(GL_READ_BUFFER);
                try {
                    glReadBuffer(save != null || Direct.isWindow(fb) ? GL_BACK : GL_FRONT);
                    glReadPixels(0,0,w,h,GL12.GL_BGRA,GL12.GL_UNSIGNED_INT_8_8_8_8_REV,0L);
                } finally { glReadBuffer(before); }
            }
            fence = glFenceSync(GL_SYNC_GPU_COMMANDS_COMPLETE,0);
        } finally {
            glPixelStorei(GL_PACK_ALIGNMENT,alignment);
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER,read);
            glBindTexture(GL_TEXTURE_2D,texture);
            glBindBuffer(GL_PIXEL_PACK_BUFFER,binding);
        }
    }

    public static void poll() {
        Pictures p = pending.peek();
        if (p == null) return;
        int state = glClientWaitSync(p.fence,0,0L);
        if (state == GL_TIMEOUT_EXPIRED) return;
        pending.remove();
        int prior = glGetInteger(GL_PIXEL_PACK_BUFFER_BINDING);
        try {
            if (state == GL_WAIT_FAILED) throw new IllegalStateException("Readback failed");
            glBindBuffer(GL_PIXEL_PACK_BUFFER,p.buffer);
            ByteBuffer data = glMapBuffer(GL_PIXEL_PACK_BUFFER,GL_READ_ONLY,(long)p.w*p.h*4,null);
            if (data == null) throw new IllegalStateException("Picture unavailable");
            int[] rgb = new int[p.w*p.h];
            try { data.order(ByteOrder.nativeOrder()).asIntBuffer().get(rgb); }
            finally { glUnmapBuffer(GL_PIXEL_PACK_BUFFER); }
            writer.execute(() -> p.write(rgb));
        } catch (RuntimeException error) {
            p.done(null,error);
        } finally {
            glBindBuffer(GL_PIXEL_PACK_BUFFER,prior);
            p.close();
        }
    }

    private void close() {
        if (fence != null) glDeleteSync(fence);
        if (buffer != 0) glDeleteBuffers(buffer);
    }

    private void write(int[] rgb) {
        try {
            BufferedImage image = new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);
            image.setRGB(0,0,w,h,rgb,(h-1)*w,-w);
            if (save != null) {
                file = save;
                int n = Math.min(w,h), x = (w-n)/2, y = (h-n)/2;
                BufferedImage thumb = new BufferedImage(64,64,BufferedImage.TYPE_INT_RGB);
                Graphics2D gfx = thumb.createGraphics();
                try { gfx.drawImage(image,0,0,64,64,x,y,x+n,y+n,null); }
                finally { gfx.dispose(); }
                ImageIO.write(thumb,"png",file);
                done(null,null);
                return;
            }
            Minecraft mc = Minecraft.getMinecraft();
            File dir = new File(mc.gameDir,"screenshots");
            dir.mkdirs();
            String base = new SimpleDateFormat("yyyy-MM-dd_HH.mm.ss").format(new Date());
            file = new File(dir,base + ".png");
            for (int i=2;file.exists();i++) file = new File(dir,base + "_" + i + ".png");
            ITextComponent result = null;
            if (rip.antimatter.early.Instant.loader()) {
                Object event = mc.addScheduledTask(() -> Class.forName("net.minecraftforge.client.ForgeHooksClient")
                        .getMethod("onScreenshot",BufferedImage.class,File.class).invoke(null,image,file)).get();
                Class<?> type = event.getClass();
                if ((Boolean)type.getMethod("isCanceled").invoke(event)) {
                    done((ITextComponent)type.getMethod("getCancelMessage").invoke(event), null);
                    return;
                }
                file = (File)type.getMethod("getScreenshotFile").invoke(event);
                result = (ITextComponent)type.getMethod("getResultMessage").invoke(event);
            }
            ImageIO.write(image,"png",file);
            TextComponentString name = new TextComponentString(file.getName());
            name.getStyle().setClickEvent(new ClickEvent(ClickEvent.Action.OPEN_FILE,file.getAbsolutePath())).setUnderlined(true);
            done(result != null ? result : new TextComponentTranslation("screenshot.success",name), null);
        } catch (Exception e) { done(null,e); }
    }

    private void done(ITextComponent message, Throwable error) {
        Minecraft mc = Minecraft.getMinecraft();
        mc.addScheduledTask(() -> {
            busy--;
            if (save != null) { icon = null; return; }
            if (message != null) mc.ingameGUI.getChatGUI().printChatMessage(message);
            if (error != null) mc.ingameGUI.getChatGUI().printChatMessage(
                    new TextComponentTranslation("screenshot.failure",error.toString()));
        });
    }
}
