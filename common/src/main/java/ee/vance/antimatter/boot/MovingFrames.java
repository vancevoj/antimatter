package ee.vance.antimatter.boot;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.client.renderer.texture.SpriteContents;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

/**
 * The pictures of a moving sprite, each made on the graphics card when it is first drawn. The game makes all of them, about a thousand small
 * textures, while an atlas is put in; with {@code render.animTex} nearly none of them is ever used.
 */
public final class MovingFrames extends Int2ObjectOpenHashMap<GpuTextureView> {
    private final SpriteContents sprite;
    private final int perRow;

    public MovingFrames(SpriteContents sprite, int perRow) {
        this.sprite = sprite;
        this.perRow = perRow;
    }

    /** Before the game draws the moving sprites of an atlas: textures cannot be made in the middle of a pass. */
    public static void ready(SpriteContents.AnimationState s) {
        if (!(s.frameTexturesByIndex instanceof MovingFrames m) || !s.needsToDraw()) return;
        var frames = s.animationInfo.frames;
        m.make(frames.get(s.frame).index());
        if (s.animationInfo.interpolateFrames) m.make(frames.get((s.frame + 1) % frames.size()).index());
    }

    private void make(int frame) {
        if (containsKey(frame)) return;
        GpuDevice device = RenderSystem.getDevice();
        NativeImage[] levels = sprite.byMipLevel;
        GpuTexture t = device.createTexture(() -> sprite.name() + " animation frame " + frame, GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING, GpuFormat.RGBA8_UNORM, sprite.width(), sprite.height(), 1, levels.length);
        CommandEncoder encoder = device.createCommandEncoder();
        ByteBuffer part = MemoryUtil.memAlloc(sprite.width() * sprite.height() * 4);
        try {
            for (int l = 0; l < levels.length; l++) {
                int w = sprite.width() >> l, h = sprite.height() >> l, x = frame % perRow * sprite.width() >> l, y = frame / perRow * sprite.height() >> l;
                long from = levels[l].getPointer() + 4L * ((long) y * levels[l].getWidth() + x), to = MemoryUtil.memAddress0(part);
                for (int r = 0; r < h; r++) MemoryUtil.memCopy(from + 4L * r * levels[l].getWidth(), to + 4L * r * w, 4L * w);
                encoder.writeToTexture(t, part.slice(0, w * h * 4), l, 0, 0, 0, w, h);
            }
        } finally {
            MemoryUtil.memFree(part);
        }
        put(frame, device.createTextureView(t));
    }
}
