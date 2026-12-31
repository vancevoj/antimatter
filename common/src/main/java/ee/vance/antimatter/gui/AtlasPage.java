package ee.vance.antimatter.gui;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL30;

/**
 * One atlas page: an RGBA8 colour texture and a 32F depth texture of the same size behind one framebuffer, cut into a
 * uniform grid of cells. Each cell holds a (16 x scale) icon plus a guard ring that must stay empty.
 */
final class AtlasPage {
    final int size;
    final int cellPx;
    final int guard;
    final int cols;
    final int capacity;
    final int colorTex;
    final int depthTex;
    final int fbo;
    final IconCell[] slots;
    private final IntArrayList free = new IntArrayList();
    long lastUsedMs;
    boolean dead;

    // batch of quads queued for this page this frame
    ByteBufferBuilder bytes;
    BufferBuilder builder;

    AtlasPage(int size, int cellPx, int guard, boolean stencil) {
        this.size = size;
        this.cellPx = cellPx;
        this.guard = guard;
        this.cols = size / cellPx;
        this.capacity = cols * cols;
        this.slots = new IconCell[capacity];
        for (int i = capacity - 1; i >= 0; i--) {
            free.add(i);
        }
        int prevTex = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        colorTex = GlStateManager._genTexture();
        GlStateManager._bindTexture(colorTex);
        params();
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, size, size, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (java.nio.ByteBuffer) null);
        depthTex = GlStateManager._genTexture();
        GlStateManager._bindTexture(depthTex);
        params();
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL14.GL_TEXTURE_COMPARE_MODE, GL11.GL_NONE);
        depthStorage(size, size, stencil);
        GlStateManager._bindTexture(prevTex);
        fbo = framebuffer(colorTex, depthTex, stencil);
    }

    /** Depth storage made exactly like the main render target's, so depth tests and depth blits behave identically. */
    static void depthStorage(int w, int h, boolean stencil) {
        if (stencil) {
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_DEPTH32F_STENCIL8, w, h, 0, GL30.GL_DEPTH_STENCIL,
                    GL30.GL_FLOAT_32_UNSIGNED_INT_24_8_REV, (java.nio.ByteBuffer) null);
        } else {
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_DEPTH_COMPONENT, w, h, 0, GL11.GL_DEPTH_COMPONENT, GL11.GL_FLOAT,
                    (java.nio.ByteBuffer) null);
        }
    }

    static int framebuffer(int color, int depth, boolean stencil) {
        int prevDraw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int prevRead = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int fb = GL30.glGenFramebuffers();
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fb);
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, color, 0);
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, stencil ? GL30.GL_DEPTH_STENCIL_ATTACHMENT : GL30.GL_DEPTH_ATTACHMENT,
                GL11.GL_TEXTURE_2D, depth, 0);
        int status = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, prevDraw);
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, prevRead);
        if (status != GL30.GL_FRAMEBUFFER_COMPLETE) {
            GL30.glDeleteFramebuffers(fb);
            GlStateManager._deleteTexture(color);
            GlStateManager._deleteTexture(depth);
            throw new IllegalStateException("icon atlas framebuffer incomplete: 0x" + Integer.toHexString(status));
        }
        return fb;
    }

    static int colorTexture(int w, int h) {
        int t = GlStateManager._genTexture();
        GlStateManager._bindTexture(t);
        params();
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, w, h, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (java.nio.ByteBuffer) null);
        return t;
    }

    static int depthTexture(int w, int h, boolean stencil) {
        int t = GlStateManager._genTexture();
        GlStateManager._bindTexture(t);
        params();
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL14.GL_TEXTURE_COMPARE_MODE, GL11.GL_NONE);
        depthStorage(w, h, stencil);
        return t;
    }

    static void params() {
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_MAX_LEVEL, 0);
    }

    long bytesUsed() {
        return (long) size * size * 8;
    }

    boolean hasFree() {
        return !free.isEmpty();
    }

    /** Takes a free slot for the cell and sets its inner origin. */
    void place(IconCell cell) {
        int s = free.removeInt(free.size() - 1);
        slots[s] = cell;
        cell.page = this;
        cell.slot = s;
        cell.px = (s % cols) * cellPx + guard;
        cell.py = (s / cols) * cellPx + guard;
    }

    /** Returns a slot. Callers only free at frame end, so no queued quad can point at a reused slot. */
    void release(IconCell cell) {
        if (cell.page == this && cell.slot >= 0 && slots[cell.slot] == cell) {
            slots[cell.slot] = null;
            free.add(cell.slot);
        }
        cell.page = null;
        cell.slot = -1;
    }

    void delete() {
        dead = true;
        if (bytes != null) {
            bytes.close();
            bytes = null;
        }
        builder = null;
        GL30.glDeleteFramebuffers(fbo);
        GlStateManager._deleteTexture(colorTex);
        GlStateManager._deleteTexture(depthTex);
    }

    BufferBuilder builder() {
        if (builder == null) {
            if (bytes == null) {
                bytes = new ByteBufferBuilder(4096);
            }
            builder = new BufferBuilder(bytes, VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        }
        return builder;
    }
}
