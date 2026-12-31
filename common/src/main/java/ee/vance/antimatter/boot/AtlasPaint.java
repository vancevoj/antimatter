package ee.vance.antimatter.boot;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.textures.GpuTexture;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import org.lwjgl.system.MemoryUtil;

import java.lang.ref.Cleaner;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A texture atlas painted on other cores and sent to the graphics card in one piece per mip level. The game makes a texture on the card for
 * every sprite, copies each mip level into it (with a barrier each) and draws it into the atlas, all on the game thread.
 *
 * <p>This is the "ready for upload" step of {@code SpriteLoader.Preparations}: it makes the mip levels of the sprites (the game's own code,
 * several sprites at a time) and then writes every still sprite to its place, border included: the border repeats the outermost pixels, as the
 * game's sampler does. Moving sprites are drawn by the game as always.
 */
public final class AtlasPaint extends CompletableFuture<Void> {
    private static final Cleaner CLEANER = Cleaner.create(r -> {
        Thread t = new Thread(r, "Antimatter atlas memory");
        t.setDaemon(true);
        return t;
    });
    /** Sprites one task takes. */
    private static final int BATCH = 24;

    /** The memory of the picture. Freed by whoever comes first: the upload, a failure, or nobody needs this object any more. */
    private static final class Levels implements Runnable {
        final long[] at;

        Levels(int width, int height, int count) {
            at = new long[count];
            for (int i = 0; i < count; i++) {
                at[i] = MemoryUtil.nmemCalloc((long) (width >> i) * (height >> i), 4);
                if (at[i] == 0) {
                    run();
                    throw new OutOfMemoryError("atlas of " + width + "x" + height);
                }
            }
        }

        @Override
        public synchronized void run() {
            for (int i = 0; i < at.length; i++) {
                if (at[i] != 0) MemoryUtil.nmemFree(at[i]);
                at[i] = 0;
            }
        }
    }

    private final int width, height, mipLevel;
    private Levels levels;
    private Cleaner.Cleanable memory;
    /** A sprite with a picture we do not know how to copy: the game draws the whole atlas. */
    private volatile boolean unusual;

    private AtlasPaint(int width, int height, int mipLevel) {
        this.width = width;
        this.height = height;
        this.mipLevel = mipLevel;
    }

    /** In place of the game's one task that makes all mip levels. */
    public static CompletableFuture<Void> start(Collection<TextureAtlasSprite> all, int width, int height, int mipLevel, Executor executor) {
        AtlasPaint p = new AtlasPaint(width, height, mipLevel);
        List<TextureAtlasSprite> sprites = new ArrayList<>(all);
        sprites.sort(Comparator.comparingInt(s -> -s.contents().width() * s.contents().height()));   // the large ones first, so that no core is left with one at the end
        try {
            p.levels = new Levels(width, height, mipLevel + 1);
            p.memory = CLEANER.register(p, p.levels);
        } catch (OutOfMemoryError e) {
            p.levels = null;
            p.unusual = true;
        }
        int tasks = Math.max(1, Math.min((sprites.size() + BATCH - 1) / BATCH, Runtime.getRuntime().availableProcessors()));
        AtomicInteger next = new AtomicInteger(), left = new AtomicInteger(tasks);
        for (int i = 0; i < tasks; i++) {
            executor.execute(() -> {
                try {
                    int size = sprites.size();
                    for (int at = next.getAndAdd(BATCH); at < size && !p.isDone(); at = next.getAndAdd(BATCH)) {
                        for (int k = at; k < Math.min(size, at + BATCH); k++) p.sprite(sprites.get(k));
                    }
                } catch (Throwable t) {
                    p.completeExceptionally(t);
                } finally {
                    if (left.decrementAndGet() == 0) p.complete(null);
                }
            });
        }
        return p;
    }

    private void sprite(TextureAtlasSprite s) {
        SpriteContents c = s.contents();
        c.increaseMipLevel(mipLevel);
        if (unusual || c.isAnimated()) return;
        for (int level = 0; level <= mipLevel; level++) {
            NativeImage image = c.byMipLevel[level];
            int w = c.width() >> level, h = c.height() >> level, pad = s.padding >> level, x = s.getX() >> level, y = s.getY() >> level, aw = width >> level, ah = height >> level;
            if (image.format() != NativeImage.Format.RGBA || image.getWidth() < w || image.getHeight() < h || w << level != c.width() || h << level != c.height()
                    || pad << level != s.padding || x << level != s.getX() || y << level != s.getY() || x + w + 2 * pad > aw || y + h + 2 * pad > ah) {
                unusual = true;
                return;
            }
            copy(image.getPointer(), image.getWidth(), w, h, levels.at[level] + 4L * ((long) y * aw + x), aw, pad);
        }
    }

    private static void copy(long from, int fromRow, int w, int h, long to, int toRow, int pad) {
        long row = toRow * 4L, line = (w + 2L * pad) * 4;
        for (int y = 0; y < h; y++) {
            long src = from + 4L * y * fromRow, dst = to + (y + pad) * row;
            int first = MemoryUtil.memGetInt(src), last = MemoryUtil.memGetInt(src + 4L * (w - 1));
            for (int x = 0; x < pad; x++) {
                MemoryUtil.memPutInt(dst + 4L * x, first);
                MemoryUtil.memPutInt(dst + 4L * (pad + w + x), last);
            }
            MemoryUtil.memCopy(src, dst + 4L * pad, 4L * w);
        }
        for (int y = 0; y < pad; y++) {
            MemoryUtil.memCopy(to + pad * row, to + y * row, line);
            MemoryUtil.memCopy(to + (pad + h - 1) * row, to + (pad + h + y) * row, line);
        }
    }

    /** Everything that does not move goes to the card. False: the game has to do it. */
    public boolean upload(GpuTexture texture) {
        if (unusual || levels == null || !Feature.BOOT_STITCH_FAST.on() || texture.getMipLevels() != mipLevel + 1 || texture.getWidth(0) != width || texture.getHeight(0) != height) {
            free();
            return false;
        }
        try {
            CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
            for (int level = 0; level <= mipLevel; level++) {
                int w = width >> level, h = height >> level;
                encoder.writeToTexture(texture, MemoryUtil.memByteBuffer(levels.at[level], w * h * 4), level, 0, 0, 0, w, h);
            }
            return true;
        } catch (RuntimeException e) {
            Guard.fail(Feature.BOOT_STITCH_FAST, e);
            return false;
        } finally {
            free();
        }
    }

    private void free() {
        if (memory != null) memory.clean();
        levels = null;
    }
}
