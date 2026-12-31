package ee.vance.antimatter.present;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.fx.Foreign;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL21C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL32C;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.Set;
import java.util.function.Consumer;

/**
 * A screenshot (F2, and the picture of a new world in the world list, taken a second after it is entered) stops the game:
 * it waits until the graphics card is through with everything, copies the picture and goes over each pixel twice, all in
 * one frame. Here the card copies it into a buffer when it gets there, a later frame finds it done, and a thread for
 * files makes the picture of it. What is done with the picture then is done where the game does it, on its own thread.
 */
public final class ShotRead {
    private record Shot(int buffer, long fence, int width, int height, Consumer<NativeImage> then) {
    }

    private static final ArrayDeque<Shot> WAITING = new ArrayDeque<>();
    private static NativeImage ready;
    private static boolean busy;

    private ShotRead() {
    }

    /** Asked once: a mod with a hand in how the picture is read gets the game's own way. */
    private static final class Others {
        static final boolean NONE = Foreign.touchingAny(Set.of("takeScreenshot"), "net.minecraft.client.Screenshot") == null
                && Foreign.touchingAny(Set.of("downloadTexture", "flipY"), "com.mojang.blaze3d.platform.NativeImage") == null;
    }

    /** The picture that was read for the call of the game that runs now, or null: it reads one itself. */
    public static NativeImage take() {
        NativeImage image = ready;
        ready = null;
        return image;
    }

    /** A picture is on its way (for the one of the world list: one at a time is enough). */
    public static boolean busy() {
        return busy;
    }

    /**
     * Starts to read {@code target}. {@code again}: the game's own code, run in a later frame, where {@link #take} has the
     * picture. False: nothing was started, the game goes on by itself.
     */
    public static boolean later(RenderTarget target, Runnable again) {
        if (ready != null || !Feature.SHOT_WORK.on() || !RenderSystem.isOnRenderThread() || !Others.NONE) return false;
        try {
            int width = target.width, height = target.height, before = GL11C.glGetInteger(GL21C.GL_PIXEL_PACK_BUFFER_BINDING);
            int buffer = GlStateManager._glGenBuffers();
            RenderSystem.bindTexture(target.getColorTextureId());
            GlStateManager._glBindBuffer(GL21C.GL_PIXEL_PACK_BUFFER, buffer);
            GL15C.glBufferData(GL21C.GL_PIXEL_PACK_BUFFER, 4L * width * height, GL15C.GL_STREAM_READ);
            NativeImage.Format.RGBA.setPackPixelStoreState();
            GlStateManager._getTexImage(GL11C.GL_TEXTURE_2D, 0, GL11C.GL_RGBA, GL11C.GL_UNSIGNED_BYTE, 0L);
            GlStateManager._glBindBuffer(GL21C.GL_PIXEL_PACK_BUFFER, before);
            WAITING.add(new Shot(buffer, GL32C.glFenceSync(GL32C.GL_SYNC_GPU_COMMANDS_COMPLETE, 0), width, height, image -> {
                ready = image;
                try {
                    again.run();
                } finally {
                    NativeImage left = take();
                    if (left != null) left.close(); // the game did not want it after all
                }
            }));
            busy = true;
            return true;
        } catch (RuntimeException e) {
            Guard.fail(Feature.SHOT_WORK, e);
            return false;
        }
    }

    /** Once per frame, after it was shown. */
    public static void frame() {
        if (WAITING.isEmpty()) return;
        Shot s = WAITING.peek();
        int state = GL32C.glClientWaitSync(s.fence, 0, 0);
        if (state == GL32C.GL_TIMEOUT_EXPIRED) return;
        WAITING.remove();
        GL32C.glDeleteSync(s.fence);
        int before = GL11C.glGetInteger(GL21C.GL_PIXEL_PACK_BUFFER_BINDING);
        GlStateManager._glBindBuffer(GL21C.GL_PIXEL_PACK_BUFFER, s.buffer);
        ByteBuffer data = GL30C.glMapBufferRange(GL21C.GL_PIXEL_PACK_BUFFER, 0, 4L * s.width * s.height, GL30C.GL_MAP_READ_BIT);
        GlStateManager._glBindBuffer(GL21C.GL_PIXEL_PACK_BUFFER, before == s.buffer ? 0 : before);
        if (data == null) {
            GlStateManager._glDeleteBuffers(s.buffer);
            busy = !WAITING.isEmpty();
            Guard.fail(Feature.SHOT_WORK, new IllegalStateException("the copy of the picture could not be read"));
            return;
        }
        Util.ioPool().execute(() -> {
            NativeImage image = null;
            try {
                image = image(MemoryUtil.memAddress(data), s.width, s.height);
            } catch (Throwable e) {
                Guard.fail(Feature.SHOT_WORK, e);
            }
            NativeImage done = image;
            Minecraft.getInstance().execute(() -> {
                int bound = GL11C.glGetInteger(GL21C.GL_PIXEL_PACK_BUFFER_BINDING);
                GlStateManager._glBindBuffer(GL21C.GL_PIXEL_PACK_BUFFER, s.buffer);
                GL15C.glUnmapBuffer(GL21C.GL_PIXEL_PACK_BUFFER);
                GlStateManager._glBindBuffer(GL21C.GL_PIXEL_PACK_BUFFER, bound == s.buffer ? 0 : bound);
                GlStateManager._glDeleteBuffers(s.buffer);
                busy = !WAITING.isEmpty();
                if (done != null) s.then.accept(done);
            });
        });
    }

    /** The picture in the copy: the lowest row comes first there, and nothing in it is transparent. */
    static NativeImage image(long copy, int width, int height) {
        NativeImage image = new NativeImage(width, height, false);
        long size = 4L * width, row = MemoryUtil.nmemAllocChecked(size); // whole rows at once: the copy may lie in memory that is slow to read
        try {
            for (int y = 0; y < height; y++) {
                MemoryUtil.memCopy(copy + y * size, row, size);
                for (int x = 0; x < width; x++) image.setPixelRGBA(x, height - 1 - y, MemoryUtil.memGetInt(row + 4L * x) | 0xFF000000);
            }
        } finally {
            MemoryUtil.nmemFree(row);
        }
        return image;
    }
}
