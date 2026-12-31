package ee.vance.antimatter.gpu.gl;

import ee.vance.antimatter.gpu.GpuTexture;
import ee.vance.antimatter.gpu.RenderTarget;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL30C;

/** A GL framebuffer: one we own, the window's (0), or a vanilla target's (read live from the vanilla object). */
final class GlTarget implements RenderTarget {
    enum Kind { OWNED, WINDOW, VANILLA }

    final Kind kind;
    // Owned targets retain their own copy compatibility across alternating surfaces.
    int sourceColor, sourceDepth;
    boolean identical;
    private final int ownFbo;
    private final GlTexture color;
    private final GlTexture depth;
    private final com.mojang.blaze3d.pipeline.RenderTarget vanilla;

    private GlTarget(Kind kind, int fbo, GlTexture color, GlTexture depth, com.mojang.blaze3d.pipeline.RenderTarget vanilla) {
        this.kind = kind;
        this.ownFbo = fbo;
        this.color = color;
        this.depth = depth;
        this.vanilla = vanilla;
    }

    static GlTarget owned(GlGuest guest, GlTexture color, GlTexture depth) {
        guest.syncFramebuffers();
        int fbo = GL30C.glGenFramebuffers();
        guest.tempDraw(fbo);
        GL30C.glFramebufferTexture2D(GL30C.GL_DRAW_FRAMEBUFFER, GL30C.GL_COLOR_ATTACHMENT0, GL11C.GL_TEXTURE_2D, color.id, 0);
        if (depth != null) {
            int attachment = depth.format().stencil ? GL30C.GL_DEPTH_STENCIL_ATTACHMENT : GL30C.GL_DEPTH_ATTACHMENT;
            GL30C.glFramebufferTexture2D(GL30C.GL_DRAW_FRAMEBUFFER, attachment, GL11C.GL_TEXTURE_2D, depth.id, 0);
        }
        guest.restoreFramebuffers();
        return new GlTarget(Kind.OWNED, fbo, color, depth, null);
    }

    static GlTarget window() {
        return new GlTarget(Kind.WINDOW, 0, null, null, null);
    }

    static GlTarget vanilla(com.mojang.blaze3d.pipeline.RenderTarget t) {
        return new GlTarget(Kind.VANILLA, -1, null, null, t);
    }

    int colorName() {
        return kind == Kind.VANILLA ? vanilla.getColorTextureId() : color.id;
    }

    int depthName() {
        return kind == Kind.VANILLA ? vanilla.getDepthTextureId() : depth.id;
    }

    int fbo() {
        return kind == Kind.VANILLA ? vanilla.frameBufferId : ownFbo;
    }

    @Override
    public int width() {
        return switch (kind) {
            case OWNED -> color.width();
            case WINDOW -> Minecraft.getInstance().getWindow().getWidth();
            case VANILLA -> vanilla.width;
        };
    }

    @Override
    public int height() {
        return switch (kind) {
            case OWNED -> color.height();
            case WINDOW -> Minecraft.getInstance().getWindow().getHeight();
            case VANILLA -> vanilla.height;
        };
    }

    @Override
    public GpuTexture color() {
        return color;
    }

    @Override
    public GpuTexture depth() {
        return depth;
    }

    @Override
    public void close() {
        if (kind == Kind.OWNED) {
            GL30C.glDeleteFramebuffers(ownFbo);
        }
    }
}
