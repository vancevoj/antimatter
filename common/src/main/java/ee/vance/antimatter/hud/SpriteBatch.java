package ee.vance.antimatter.hud;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexFormat;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

import java.util.Locale;

/**
 * HUD sprite batching: consecutive sprite blits of the in-game HUD (hotbar, hearts, armor, food, air, experience bar,
 * effect icons, crosshair) that share every piece of draw state go out as one draw instead of one draw each.
 *
 * <p>Exact: each blit's four vertices are vanilla's (same pose transform, same values, same order), and the queue is
 * drawn with vanilla's own call before anything can change what that draw would see: any GL state setter, any texture
 * upload or parameter, framebuffer, viewport, program, vertex array or buffer binding, any other draw, the shader,
 * shader texture, shader color or matrices of {@code RenderSystem}, and the end of the HUD pass. Blend enable is the
 * one exception: vanilla turns it on and off around every heart, so the queue records its value and draws with it. So the merged draw
 * runs in the same state as each of vanilla's draws, its primitives in the same order; one draw of n quads rasterizes
 * like n draws of one quad. Only the HUD pass is batched (menus keep vanilla's path).
 */
public final class SpriteBatch {
    private static ByteBufferBuilder bytes;
    private static BufferBuilder builder;
    private static int pending;
    private static boolean flushing;
    /** Blend enable the queued sprites were made under. Vanilla toggles blend around every heart; the queue survives a toggle that comes back before the next sprite, and is drawn with this value restored otherwise. */
    private static boolean batchBlend;
    private static final net.neoforged.neoforge.client.GlStateBackup PROBE = new net.neoforged.neoforge.client.GlStateBackup();
    /** Inside Gui.render. */
    public static boolean inHud;

    public static long sprites;
    public static long draws;
    public static long bypass;
    private static long frameSprites;
    private static long frameDraws;
    private static double avgSprites;
    private static double avgDraws;

    private SpriteBatch() {
    }

    public static boolean active() {
        return inHud && Feature.HUD_BATCH.on() && !flushing;
    }

    /** One blit, vanilla's vertices (GuiGraphics.innerBlit, position and texture). The caller set texture and shader. */
    public static void add(Matrix4f m, int x1, int x2, int y1, int y2, int z, float u0, float u1, float v0, float v1) {
        GlStateManager._backupGlState(PROBE); // field copies of GlStateManager's cache, no GL call
        if (pending > 0 && PROBE.blendEnabled != batchBlend) {
            flush();
        }
        if (pending == 0) {
            batchBlend = PROBE.blendEnabled;
        }
        if (builder == null) {
            if (bytes == null) {
                bytes = new ByteBufferBuilder(4096);
            }
            builder = new BufferBuilder(bytes, VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        }
        builder.addVertex(m, (float) x1, (float) y1, (float) z).setUv(u0, v0);
        builder.addVertex(m, (float) x1, (float) y2, (float) z).setUv(u0, v1);
        builder.addVertex(m, (float) x2, (float) y2, (float) z).setUv(u1, v1);
        builder.addVertex(m, (float) x2, (float) y1, (float) z).setUv(u1, v0);
        pending++;
        sprites++;
        frameSprites++;
    }

    public static boolean pending() {
        return pending > 0;
    }

    /** Draws the queue with vanilla's call in the current state (which is the queue's state, see the class note). */
    public static void flush() {
        if (pending == 0 || flushing || !RenderSystem.isOnRenderThread()) {
            return;
        }
        flushing = true;
        try {
            BufferBuilder b = builder;
            builder = null;
            pending = 0;
            MeshData mesh = b.build();
            if (mesh != null) {
                // every other piece of state is the queue's (any change flushed first); blend enable may have been
                // toggled since the last sprite, so the queue's value is put back for its draw
                GlStateManager._backupGlState(PROBE);
                boolean now = PROBE.blendEnabled;
                if (now != batchBlend) {
                    blend(batchBlend);
                }
                BufferUploader.drawWithShader(mesh);
                if (now != batchBlend) {
                    blend(now);
                }
                draws++;
                frameDraws++;
            }
        } catch (Throwable t) {
            Guard.fail(Feature.HUD_BATCH, t);
        } finally {
            flushing = false;
        }
    }

    private static void blend(boolean on) {
        if (on) {
            GlStateManager._enableBlend();
        } else {
            GlStateManager._disableBlend();
        }
    }

    /**
     * A draw reached the GL without passing a flush point first (a path this batcher does not know): draw the queue
     * with every binding that draw set up saved and restored, then leave batching off for the session.
     */
    public static void flushDeep() {
        if (pending == 0 || flushing || !RenderSystem.isOnRenderThread()) {
            return;
        }
        int prevProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        int prevVao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
        int prevArray = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
        int prevActive = GlStateManager._getActiveTexture();
        GlStateManager._activeTexture(GL13.GL_TEXTURE0);
        int prevUnit0 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        flush();
        GlStateManager._activeTexture(GL13.GL_TEXTURE0);
        GlStateManager._bindTexture(prevUnit0);
        GlStateManager._glUseProgram(prevProgram);
        BufferUploader.invalidate();
        GlStateManager._glBindVertexArray(prevVao);
        GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, prevArray);
        GlStateManager._activeTexture(prevActive);
        bypass++;
        Guard.disable(Feature.HUD_BATCH, "a draw bypassed the HUD sprite batch's flush points");
    }

    /** End of the HUD pass: draw what is queued, keep per-frame averages. */
    public static void endHud() {
        flush();
        inHud = false;
        avgSprites = avgSprites * 0.95 + frameSprites * 0.05;
        avgDraws = avgDraws * 0.95 + frameDraws * 0.05;
        frameSprites = 0;
        frameDraws = 0;
    }

    public static String stats() {
        return String.format(Locale.ROOT, "HUD sprite batch: %d sprites in %d draws (%.1f sprites in %.1f draws per frame), %d bypasses",
                sprites, draws, avgSprites, avgDraws, bypass);
    }
}
