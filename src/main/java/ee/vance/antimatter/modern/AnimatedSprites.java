package ee.vance.antimatter.modern;

import com.mojang.blaze3d.pipeline.PipelineCache;
import com.mojang.blaze3d.pipeline.ShaderSource;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.Identifier;
import org.lwjgl.system.MemoryUtil;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Water, fire, lanterns and everything else that moves in a sheet of textures ({@code render.animTex}). Twenty times a
 * second the game draws each of about 40 moving sprites into each of five sizes of the block sheet, and every one of
 * these 200 little draws has a texture and a buffer of its own. Here all their frames lie in one texture, so a size of
 * the sheet is one draw. Nothing has to be left out, so nothing can be seen standing still. The same texels at the same
 * places: twice at the start both ways are drawn and read back from the graphics card.
 */
public final class AnimatedSprites {
    private static final int SIZE = 48, WIDE = 1024;
    private static final VertexFormat FORMAT = VertexFormat.builder(1).addAttribute("Place", GpuFormat.RGBA32_FLOAT).addAttribute("Frames", GpuFormat.RGBA32_FLOAT).addAttribute("Extent", GpuFormat.RGBA32_FLOAT).build();
    private static final RenderPipeline PIPELINE = RenderPipeline.builder().withLocation(id("sprites")).withVertexShader(id("sprites")).withFragmentShader(id("sprites"))
            .withBindGroupLayout(BindGroupLayouts.SPRITE).withVertexBinding(0, FORMAT).withPrimitiveTopology(PrimitiveTopology.TRIANGLES).withColorTargetState(ColorTargetState.DEFAULT).build();
    private static final String VERTEX = """
            #version 330
            #extension GL_ARB_separate_shader_objects : require
            layout(location = 0) in vec4 Place;
            layout(location = 1) in vec4 Frames;
            layout(location = 2) in vec4 Extent;
            layout(location = 0) out vec2 texel;
            layout(location = 1) flat out vec4 frames;
            layout(location = 2) flat out vec4 extent;
            const vec2[] corners = vec2[](vec2(0, 0), vec2(1, 0), vec2(0, 1), vec2(0, 1), vec2(1, 0), vec2(1, 1));
            void main() {
                vec2 at = corners[gl_VertexIndex];
                gl_Position = vec4(Place.xy + Place.zw * at, 0.0, 1.0);
                texel = (Extent.xy + 2.0 * Extent.z) * at - Extent.z;
                frames = Frames;
                float level = floor((Extent.w + 0.5) / 1000.0);
                extent = vec4(Extent.xy, Extent.w / 1000.0 - level, level);
            }
            """, FRAGMENT = """
            #version 330
            #extension GL_ARB_separate_shader_objects : require
            uniform sampler2D Sprite;
            layout(location = 0) in vec2 texel;
            layout(location = 1) flat in vec4 frames;
            layout(location = 2) flat in vec4 extent;
            layout(location = 0) out vec4 fragColor;
            void main() {
                ivec2 at = ivec2(clamp(floor(texel), vec2(0.0), extent.xy - 1.0));
                int level = int(extent.w + 0.5);
                vec4 now = texelFetch(Sprite, at + ivec2(frames.xy), level);
                fragColor = extent.z < 0.0005 ? now : mix(now, texelFetch(Sprite, at + ivec2(frames.zw), level), extent.z);
            }
            """;
    private static PipelineCache compiled;
    private static long ticks, drawn, compared;

    private AnimatedSprites() {
    }

    private static Identifier id(String name) {
        return Identifier.fromNamespaceAndPath("antimatter", "sheet/" + name);
    }

    private static final class Texts implements ShaderSource {
        @Override
        public String getShader(Identifier id, ShaderType type) {
            return type == ShaderType.VERTEX ? VERTEX : FRAGMENT;
        }

        @Override
        public CachedIncludeSource getInclude(Identifier id) {
            return null;
        }

        @Override
        public void close() {
        }
    }

    /** One moving sprite: its place in the sheet of textures and where its frames lie in ours. */
    private record Moving(TextureAtlasSprite sprite, SpriteContents.AnimationState state, Int2IntOpenHashMap frames) {
    }

    /** All frames of one of the game's sheets. Belongs to it and goes with it. */
    public static final class Sheet {
        private final List<SpriteContents.AnimationState> made;
        private final List<Moving> sprites = new ArrayList<>();
        private GpuTexture texture;
        /**
         * All sizes at once, and the shader names the one it wants. With a view of one size it would ask for the first of that view: OpenGL counts from there, but Intel's drivers
         * for Windows and Macs count from the first of the texture, and everything but the largest size was wrong (Antimatter Shaders issue 3, benchmark reports).
         */
        private GpuTextureView view;
        private boolean usable;
        /** The sprites are in place; if not, the game has to draw them. */
        public boolean drew;
        private int calls;

        private Sheet(List<SpriteContents.AnimationState> states) {
            made = states;
        }

        public void close() {
            if (view != null) view.close();
            if (texture != null) texture.close();
            view = null;
            texture = null;
            usable = false;
        }
    }

    /** The game's {@code uploadAnimationFrames}. */
    public static Sheet draw(Sheet had, List<TextureAtlasSprite> all, List<SpriteContents.AnimationState> states, GpuTextureView[] levels, Runnable game) {
        if (had != null) had.drew = false;
        if (!Feature.ANIM_TEX.on() || states.isEmpty()) return had;
        Sheet s = had;
        try {
            if (s == null || s.made != states) {
                if (s != null) s.close();
                s = lay(all, states, levels.length);
            }
            if (!s.usable) return s;
            s.drew = true;
            int n = 0;
            for (Moving m : s.sprites) if (m.state.needsToDraw()) n++;
            if (n == 0) return s;
            write(s, levels, n);
            if (++s.calls == 1 || s.calls == 12) check(s, levels, game);
            ticks++;
            drawn += n;
            return s;
        } catch (Throwable t) {
            Guard.fail(Feature.ANIM_TEX, t);
            if (s != null) s.close();
            return null;
        }
    }

    private static Sheet lay(List<TextureAtlasSprite> all, List<SpriteContents.AnimationState> states, int levels) {
        Sheet s = new Sheet(states);
        List<TextureAtlasSprite> moving = all.stream().filter(x -> x.contents().isAnimated()).toList();
        if (moving.size() != states.size()) return s;
        for (int i = 0; i < states.size(); i++) {
            s.sprites.add(new Moving(moving.get(i), states.get(i), new Int2IntOpenHashMap()));
            if (moving.get(i).contents().byMipLevel.length != levels || states.get(i).animationInfo != moving.get(i).contents().animatedTexture) return s;
        }
        // rows of frames, the tallest sprites first; every frame begins where the smallest size has a whole texel
        int grid = 1 << levels - 1, wide = WIDE, x = 0, y = 0, row = 0;
        List<Moving> sorted = new ArrayList<>(s.sprites);
        sorted.sort((a, b) -> b.sprite.contents().height() - a.sprite.contents().height());
        for (Moving m : sorted) wide = Math.max(wide, up(m.sprite.contents().width(), grid));
        for (Moving m : sorted) {
            int w = up(m.sprite.contents().width(), grid), h = up(m.sprite.contents().height(), grid);
            var frames = m.state.animationInfo.uniqueFrames;
            for (int i = 0; i < frames.size(); i++) {
                if (x + w > wide) {
                    x = 0;
                    y += row;
                    row = 0;
                }
                m.frames.put(frames.getInt(i), x | y << 16);
                x += w;
                row = Math.max(row, h);
            }
        }
        int high = y + row;
        GpuDevice d = RenderSystem.getDevice();
        if (high == 0 || high >= 1 << 15 || Math.max(wide, high) > d.getDeviceInfo().limits().maxTextureSizeForFormat(GpuFormat.RGBA8_UNORM)) return s;
        s.texture = d.createTexture(() -> "Antimatter moving sprites", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING, GpuFormat.RGBA8_UNORM, wide, high, 1, levels);
        CommandEncoder e = d.createCommandEncoder();
        for (int l = 0; l < levels; l++) {
            try (NativeImage image = new NativeImage(wide >> l, high >> l, true)) {
                long to = MemoryUtil.memAddress(image.getPixelBytes());
                for (Moving m : s.sprites) {
                    SpriteContents c = m.sprite.contents();
                    NativeImage from = c.byMipLevel[l];
                    long p = MemoryUtil.memAddress(from.getPixelBytes());
                    int w = c.width() >> l, h = c.height() >> l, perRow = m.state.animationInfo.frameRowSize;
                    for (var f : m.frames.int2IntEntrySet()) {
                        int k = f.getIntKey(), fx = (k % perRow * c.width()) >> l, fy = (k / perRow * c.height()) >> l, tx = (f.getIntValue() & 0xffff) >> l, ty = (f.getIntValue() >>> 16) >> l;
                        for (int r = 0; r < h; r++) MemoryUtil.memCopy(p + ((long) (fy + r) * from.getWidth() + fx) * 4, to + ((long) (ty + r) * (wide >> l) + tx) * 4, w * 4L);
                    }
                }
                image.writeToGpuTexture(e, s.texture, l, 0, 0, 0);
            }
        }
        s.view = d.createTextureView(s.texture, 0, levels);
        s.usable = true;
        return s;
    }

    private static int up(int n, int grid) {
        return n + grid - 1 & -grid;
    }

    private static void write(Sheet s, GpuTextureView[] levels, int n) {
        if (compiled == null) compiled = new PipelineCache(RenderSystem.getPipelineBuilder(), new Texts());
        CommandEncoder e = RenderSystem.getDevice().createCommandEncoder();
        GpuBufferSlice.MappedView view = e.transientMemory().allocateGpuMapped((long) n * SIZE * levels.length, 16, GpuBuffer.USAGE_VERTEX);
        long p = MemoryUtil.memAddress(view.data());
        for (int l = 0; l < levels.length; l++) {
            // sizes of the whole sheet, not of this view: the view is one level already
            float wide = levels[l].getWidth(0), high = levels[l].getHeight(0);
            for (Moving m : s.sprites) {
                SpriteContents.AnimationState a = m.state;
                if (!a.needsToDraw()) continue;
                TextureAtlasSprite sprite = m.sprite;
                SpriteContents c = sprite.contents();
                var info = a.animationInfo;
                var frames = info.frames;
                var now = frames.get(a.frame);
                int pad = sprite.padding >> l, w = c.width() >> l, h = c.height() >> l, from = m.frames.get(now.index), next = from, progress = 0;
                if (info.interpolateFrames) {
                    next = m.frames.get(frames.get((a.frame + 1) % frames.size()).index);
                    progress = (int) ((float) a.subFrame / now.time * 1000.0F);
                }
                put(p, (sprite.getX() >> l) / wide * 2 - 1, (sprite.getY() >> l) / high * 2 - 1, (w + 2 * pad) / wide * 2, (h + 2 * pad) / high * 2);
                put(p + 16, (from & 0xffff) >> l, (from >>> 16) >> l, (next & 0xffff) >> l, (next >>> 16) >> l);
                put(p + 32, w, h, pad, progress + 1000 * l);
                p += SIZE;
            }
        }
        GpuBufferSlice slice = view.slice();
        view.close();
        for (int l = 0; l < levels.length; l++) {
            try (RenderPass pass = e.createRenderPass(() -> "Moving sprites", RenderPassLayouts.COLOR_ONLY, levels[l])) {
                CompiledRenderPipeline c = compiled.get(PIPELINE, pass.activeSubpass());
                if (c == null) throw new IllegalStateException("the shader does not compile");
                pass.setPipeline(c);
                pass.setUniform("Sprite", s.view, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST, true));
                pass.setVertexBuffer(0, slice.slice((long) l * n * SIZE, (long) n * SIZE));
                pass.draw(6, n, 0, 0);
            }
        }
    }

    private static void put(long p, float a, float b, float c, float d) {
        MemoryUtil.memPutFloat(p, a);
        MemoryUtil.memPutFloat(p + 4, b);
        MemoryUtil.memPutFloat(p + 8, c);
        MemoryUtil.memPutFloat(p + 12, d);
    }

    /** What we just drew against what the game draws for the same moment, texel by texel, once the graphics card is done. */
    private static void check(Sheet s, GpuTextureView[] levels, Runnable game) {
        long size = 0;
        List<int[]> places = new ArrayList<>();
        for (Moving m : s.sprites) {
            if (!m.state.needsToDraw()) continue;
            for (int l = 0; l < levels.length; l++) {
                int w = m.sprite.contents().width() + 2 * m.sprite.padding >> l, h = m.sprite.contents().height() + 2 * m.sprite.padding >> l;
                places.add(new int[]{l, m.sprite.getX() >> l, m.sprite.getY() >> l, w, h, (int) size});
                size += (long) w * h * 4;
            }
        }
        long one = size;
        GpuDevice d = RenderSystem.getDevice();
        GpuBuffer b = d.createBuffer(() -> "Antimatter moving sprites check", GpuBuffer.USAGE_COPY_DST | GpuBuffer.USAGE_MAP_READ, one * 2);
        CommandEncoder e = d.createCommandEncoder();
        GpuTexture sheet = levels[0].texture();
        for (int[] p : places) e.copyTextureToBuffer(sheet, b, p[5], p[0], p[1], p[2], p[3], p[4]);
        game.run();
        for (int[] p : places) e.copyTextureToBuffer(sheet, b, one + p[5], p[0], p[1], p[2], p[3], p[4]);
        RenderSystem.queueFencedTask(() -> {
            try (var view = b.map(true, false)) {
                long p = MemoryUtil.memAddress(view.data()), off = 0;
                for (long i = 0; i < one; i++) if (Math.abs((MemoryUtil.memGetByte(p + i) & 255) - (MemoryUtil.memGetByte(p + one + i) & 255)) > 1) off++;
                compared += one / 4;
                if (off > 0) Guard.disable(Feature.ANIM_TEX, "moving textures came out different (" + off + " of " + one + ")");
            } catch (Throwable t) {
                Guard.fail(Feature.ANIM_TEX, t);
            }
            b.close();
        });
    }

    public static String stats() {
        return String.format(Locale.ROOT, "Moving textures: %s, %d ticks with %.0f sprites each, %d texels compared with the game's", Feature.ANIM_TEX.on() ? "one draw per size" : "one by one", ticks, (double) drawn / Math.max(1, ticks), compared);
    }
}
