package ee.vance.antimatter.gpu.gl;

import com.mojang.blaze3d.platform.GlStateManager;
import ee.vance.antimatter.gpu.GpuFormat;
import ee.vance.antimatter.gpu.GpuTexture;
import ee.vance.antimatter.gpu.RenderPass;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL12C;
import org.lwjgl.opengl.GL30C;

import java.nio.ByteBuffer;

/**
 * GL texture. Bound only through vanilla's cached setter (its binding cache stays true) and deleted through vanilla's
 * delete (which clears that cache). Sampling parameters live on the texture, set only when they change: no sampler
 * objects, which would leak onto vanilla's textures sharing a unit.
 */
final class GlTexture implements GpuTexture {
    final int id;
    private final GpuFormat format;
    private final int width;
    private final int height;
    private RenderPass.Sampler sampler = RenderPass.Sampler.NEAREST_REPEAT;
    /** Owned elsewhere (vanilla or a mod): never deleted here, sampling state set at every use. */
    private final boolean borrowed;

    private GlTexture(int id, GpuFormat format, int width, int height, boolean borrowed) {
        this.id = id;
        this.format = format;
        this.width = width;
        this.height = height;
        this.borrowed = borrowed;
    }

    /** A texture another owner made and deletes (see {@code GuestState.borrowTexture2D}). */
    static GlTexture borrow(int id, GpuFormat format, int width, int height) {
        return new GlTexture(id, format, width, height, true);
    }

    static GlTexture create(GpuFormat format, int width, int height) {
        int id = GlStateManager._genTexture();
        GlStateManager._bindTexture(id);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MIN_FILTER, GL11C.GL_NEAREST);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MAG_FILTER, GL11C.GL_NEAREST);
        switch (format) {
            case RGBA8 -> GL11C.glTexImage2D(GL11C.GL_TEXTURE_2D, 0, GL11C.GL_RGBA8, width, height, 0, GL11C.GL_RGBA,
                    GL11C.GL_UNSIGNED_BYTE, (ByteBuffer) null);
            case R8 -> GL11C.glTexImage2D(GL11C.GL_TEXTURE_2D, 0, GL30C.GL_R8, width, height, 0, GL11C.GL_RED,
                    GL11C.GL_UNSIGNED_BYTE, (ByteBuffer) null);
            case R32F -> GL11C.glTexImage2D(GL11C.GL_TEXTURE_2D, 0, GL30C.GL_R32F, width, height, 0, GL11C.GL_RED,
                    GL11C.GL_FLOAT, (ByteBuffer) null);
            case RGBA16F -> GL11C.glTexImage2D(GL11C.GL_TEXTURE_2D, 0, GL30C.GL_RGBA16F, width, height, 0, GL11C.GL_RGBA,
                    GL30C.GL_HALF_FLOAT, (ByteBuffer) null);
            // Exactly vanilla 1.21.1's RenderTarget depth allocation: unsized, from float data.
            case DEPTH_VANILLA -> GL11C.glTexImage2D(GL11C.GL_TEXTURE_2D, 0, GL11C.GL_DEPTH_COMPONENT, width, height, 0,
                    GL11C.GL_DEPTH_COMPONENT, GL11C.GL_FLOAT, (ByteBuffer) null);
            case DEPTH32F -> GL11C.glTexImage2D(GL11C.GL_TEXTURE_2D, 0, GL30C.GL_DEPTH_COMPONENT32F, width, height, 0,
                    GL11C.GL_DEPTH_COMPONENT, GL11C.GL_FLOAT, (ByteBuffer) null);
            case DEPTH32F_STENCIL8 -> GL11C.glTexImage2D(GL11C.GL_TEXTURE_2D, 0, GL30C.GL_DEPTH32F_STENCIL8, width, height, 0,
                    GL30C.GL_DEPTH_STENCIL, GL30C.GL_FLOAT_32_UNSIGNED_INT_24_8_REV, (ByteBuffer) null);
        }
        return new GlTexture(id, format, width, height, false);
    }

    /** Pixel upload, tightly packed. The texture stays bound on the active unit (vanilla's cache knows); unpack state is set, not trusted. */
    void write(ByteBuffer data, int x, int y, int w, int h) {
        GlStateManager._bindTexture(id);
        GlStateManager._pixelStore(GL11C.GL_UNPACK_ALIGNMENT, 1);
        GlStateManager._pixelStore(GL11C.GL_UNPACK_ROW_LENGTH, 0);
        GlStateManager._pixelStore(GL11C.GL_UNPACK_SKIP_PIXELS, 0);
        GlStateManager._pixelStore(GL11C.GL_UNPACK_SKIP_ROWS, 0);
        if (format.depth) {
            throw new ee.vance.antimatter.gpu.GpuException("no uploads into depth textures");
        }
        int layout = format == GpuFormat.RGBA8 || format == GpuFormat.RGBA16F ? GL11C.GL_RGBA : GL11C.GL_RED;
        int type = format == GpuFormat.R32F ? GL11C.GL_FLOAT : format == GpuFormat.RGBA16F ? GL30C.GL_HALF_FLOAT : GL11C.GL_UNSIGNED_BYTE;
        GL11C.glTexSubImage2D(GL11C.GL_TEXTURE_2D, 0, x, y, w, h, layout, type, data);
        GlStateManager._pixelStore(GL11C.GL_UNPACK_ALIGNMENT, 4);
    }

    /** With this texture bound on the active unit: make its sampling match. */
    void applySampler(RenderPass.Sampler s) {
        if (s == RenderPass.Sampler.OWNERS || s == sampler && !borrowed) {
            return;
        }
        boolean linear = s == RenderPass.Sampler.LINEAR_CLAMP || s == RenderPass.Sampler.LINEAR_REPEAT;
        boolean clamp = s == RenderPass.Sampler.NEAREST_CLAMP || s == RenderPass.Sampler.LINEAR_CLAMP;
        int filter = linear ? GL11C.GL_LINEAR : GL11C.GL_NEAREST;
        int wrap = clamp ? GL12C.GL_CLAMP_TO_EDGE : GL11C.GL_REPEAT;
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MIN_FILTER, filter);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MAG_FILTER, filter);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_WRAP_S, wrap);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_WRAP_T, wrap);
        sampler = s;
    }

    @Override
    public GpuFormat format() {
        return format;
    }

    @Override
    public int width() {
        return width;
    }

    @Override
    public int height() {
        return height;
    }

    @Override
    public void close() {
        if (borrowed) {
            return;
        }
        GlStateManager._deleteTexture(id);
    }
}
