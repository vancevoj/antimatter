package rip.antimatter.land;

import com.mojang.blaze3d.pipeline.PipelineCache;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.ShaderSource;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import rip.antimatter.machine.Machine;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.fog.FogRenderer;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.material.Fluids;
import org.joml.Matrix4fc;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryUtil;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.charset.StandardCharsets;

/**
 * Draws distant land on Minecraft 26.4.1, on Vulkan and OpenGL alike. This version counts depth backwards in floating point
 * numbers, which are as fine far away as close by, so the land is simply part of the game's own pass: after the real chunks,
 * so whatever they hide costs next to nothing, and before the sky.
 */
public final class LandDraw {
    /** Bytes of a page. */
    static final int PAGE = LandMesher.PAGE * 8;
    private static final int VIEW = 160 + LandSkin.PICTURES * 4;
    private final float[] pictures = new float[LandSkin.PICTURES];
    private Object picturesOf;
    private static final BindGroupLayout LAYOUT = BindGroupLayout.builder().withUniform("LandView", UniformType.UNIFORM_BUFFER).withUniform("LandCut", UniformType.UNIFORM_BUFFER)
            .withUniform("LandSlots", UniformType.TEXEL_BUFFER, GpuFormat.RG32_UINT).withUniform("LandLight", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("LandBlocks", UniformType.COMBINED_IMAGE_SAMPLER).build();
    private static final BindGroupLayout CLOSE = BindGroupLayout.builder().withUniform("LandView", UniformType.UNIFORM_BUFFER).withUniform("LandSlots", UniformType.TEXEL_BUFFER, GpuFormat.RG32_UINT)
            .withUniform("LandLight", UniformType.COMBINED_IMAGE_SAMPLER).withUniform("LandBlocks", UniformType.COMBINED_IMAGE_SAMPLER).build();
    private static final RenderPipeline PIPELINE = RenderPipeline.builder().withLocation(id()).withVertexShader(id()).withFragmentShader(id())
            .withBindGroupLayout(BindGroupLayouts.PROJECTION).withBindGroupLayout(LAYOUT).withPrimitiveTopology(PrimitiveTopology.TRIANGLES).withCull(true)
            .withColorTargetState(ColorTargetState.DEFAULT).withDepthStencilState(DepthStencilState.DEFAULT).build();
    /** Real chunks far away: what is solid, and water and glass over it. */
    private static final RenderPipeline NEAR = near(ColorTargetState.DEFAULT, "near"), CLEAR = near(new ColorTargetState(BlendFunction.TRANSLUCENT), "clear");

    private static RenderPipeline near(ColorTargetState colour, String name) {
        Identifier texts = Identifier.fromNamespaceAndPath("antimatter", "land_close");
        return RenderPipeline.builder().withLocation(Identifier.fromNamespaceAndPath("antimatter", "land_" + name)).withVertexShader(texts).withFragmentShader(texts)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION).withBindGroupLayout(CLOSE).withPrimitiveTopology(PrimitiveTopology.TRIANGLES).withCull(true)
                .withColorTargetState(colour).withDepthStencilState(DepthStencilState.DEFAULT).build();
    }
    private final LandPool pool = new LandPool(0);
    private final int most;
    private GpuBuffer slots, corners, view, cut;
    private PipelineCache compiled;
    private int cutVersion = -1;
    private ByteBuffer scratch = MemoryUtil.memAlloc(4096);
    /** The draws of a frame in the two forms graphics drivers take them. */
    private IntBuffer mixed = MemoryUtil.memAllocInt(3 * 2048), counts = MemoryUtil.memAllocInt(2048), bases = MemoryUtil.memAllocInt(2048);
    private PointerBuffer firsts = MemoryUtil.memCallocPointer(2048);

    public LandDraw() {
        // A sixteenth of the graphics card's memory, 32 to 256 MB; the land seldom needs more than 40.
        long bytes = Machine.vramKb > 0 ? Math.clamp(Machine.vramKb * 1024 / 16, 32L << 20, 256L << 20) : 64L << 20;
        most = (int) (Math.min(bytes, Integer.toUnsignedLong(RenderSystem.getDevice().getDeviceInfo().limits().maxTexelBufferElements()) * 8) / PAGE);
    }

    private static Identifier id() {
        return Identifier.fromNamespaceAndPath("antimatter", "land");
    }

    /** The texts are those of the older version too. No resource pack replaces them. */
    private static final class Texts implements ShaderSource {
        @Override
        public String getShader(Identifier id, ShaderType type) {
            String file = "/assets/antimatter/shaders/gpu/" + id.getPath() + (type == ShaderType.VERTEX ? ".vsh" : ".fsh");
            try (InputStream in = LandDraw.class.getResourceAsStream(file)) {
                if (in == null) throw new IllegalStateException(file + " is missing");
                return new String(in.readAllBytes(), StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new IllegalStateException(file, e);
            }
        }

        @Override
        public CachedIncludeSource getInclude(Identifier id) {
            return null;
        }

        @Override
        public void close() {
        }
    }

    LandPool pool() {
        return pool;
    }

    long size() {
        return (long) pool.pages() * PAGE;
    }

    long used() {
        return (long) (pool.pages() - pool.free()) * PAGE;
    }

    /** Twice the memory, with everything that is in it. False when there may be no more. */
    boolean grow(int need) {
        int pages = Math.min(most, Math.max(Math.max(8 << 20 >> 9, pool.pages() * 2), pool.pages() + need));
        if (pages <= pool.pages()) return false;
        GpuBuffer larger = RenderSystem.getDevice().createBuffer(() -> "Distant land", GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER | GpuBuffer.USAGE_COPY_DST | GpuBuffer.USAGE_COPY_SRC, (long) pages * PAGE);
        if (slots != null) {
            encoder().copyToBuffer(slots.slice(), larger.slice(0, slots.size()));
            slots.close();
        }
        slots = larger;
        pool.grow(pages);
        return true;
    }

    void write(int page, int[] data) {
        ByteBuffer b = scratch(data.length * 4);
        b.asIntBuffer().put(data);
        encoder().writeToBuffer(slots.slice((long) page * PAGE, data.length * 4L), b);
    }

    private static CommandEncoder encoder() {
        return RenderSystem.getDevice().createCommandEncoder();
    }

    private ByteBuffer scratch(int bytes) {
        if (scratch.capacity() < bytes) scratch = MemoryUtil.memRealloc(scratch, Math.max(bytes, scratch.capacity() * 2));
        return scratch.clear().limit(bytes);
    }

    /** Before the pass begins: buffers may only be written outside of one. */
    void prepare(Land.LandFrame f, Matrix4fc turn, double x, double y, double z, double perBlock, FogData fog) {
        if (view == null) {
            view = RenderSystem.getDevice().createBuffer(() -> "Land view", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, VIEW);
            cut = RenderSystem.getDevice().createBuffer(() -> "Land cut", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, LandMask.BYTES);
            ByteBuffer i = corners();
            corners = RenderSystem.getDevice().createBuffer(() -> "Land corners", GpuBuffer.USAGE_INDEX | GpuBuffer.USAGE_COPY_DST, i);
            MemoryUtil.memFree(i);
            compiled = new PipelineCache(RenderSystem.getPipelineBuilder(), new Texts());
        }
        ByteBuffer v = scratch(VIEW);
        turn.get(0, v);
        int bx = (int) Math.floor(x), by = (int) Math.floor(y), bz = (int) Math.floor(z);
        v.putInt(64, bx).putInt(68, by).putInt(72, bz).putInt(76, f.sky());
        v.putFloat(80, (float) (x - bx)).putFloat(84, (float) (y - by)).putFloat(88, (float) (z - bz)).putFloat(92, (float) (1 / perBlock));
        v.putFloat(96, fog.color.x).putFloat(100, fog.color.y).putFloat(104, fog.color.z).putFloat(108, 1);
        if (FogRenderer.fogEnabled) v.putFloat(112, fog.renderDistanceStart).putFloat(116, fog.renderDistanceEnd).putFloat(120, fog.environmentalStart).putFloat(124, fog.environmentalEnd);
        else v.putFloat(112, 1e9f).putFloat(116, 2e9f).putFloat(120, 1e9f).putFloat(124, 2e9f);
        TextureAtlasSprite water = Minecraft.getInstance().getModelManager().getFluidStateModelSet().get(Fluids.WATER.defaultFluidState()).stillMaterial().sprite();
        v.putFloat(128, water.getU0()).putFloat(132, water.getV0()).putFloat(136, water.getU1() - water.getU0()).putFloat(140, water.getV1() - water.getV0());
        v.putFloat(144, 0).putFloat(148, 0).putFloat(152, f.pictures() ? 1 : 0).putFloat(156, 0); // the first two: only the older version compares depths itself
        if (picturesOf != LandWorld.picturesOf()) {
            picturesOf = LandWorld.picturesOf();
            LandWorld.pictures(pictures);
        }
        for (int i = 0; i < pictures.length; i++) v.putFloat(160 + i * 4, pictures[i]);
        encoder().writeToBuffer(view.slice(), v);
        if (cutVersion != f.mask().version()) {
            cutVersion = f.mask().version();
            ByteBuffer c = scratch(LandMask.BYTES);
            f.mask().write(c);
            encoder().writeToBuffer(cut.slice(), c);
        }
        LandList list = f.list();
        if (counts.capacity() < list.size) {
            int size = list.size * 2;
            mixed = MemoryUtil.memRealloc(mixed, size * 3);
            counts = MemoryUtil.memRealloc(counts, size);
            bases = MemoryUtil.memRealloc(bases, size);
            MemoryUtil.memFree(firsts);
            firsts = MemoryUtil.memCallocPointer(size); // every draw begins at the start of the corner list
        }
        for (int i = 0; i < list.size; i++) {
            int corners = list.count[i] * 6, base = list.first[i] * 4;
            mixed.put(i * 3, 0).put(i * 3 + 1, corners).put(i * 3 + 2, base);
            counts.put(i, corners);
            bases.put(i, base);
        }
    }

    /** Inside the game's pass, right after the real chunks. */
    void draw(RenderPass pass, LandList list, boolean twice) {
        CompiledRenderPipeline p = compiled.get(PIPELINE, pass.activeSubpass());
        if (p == null) throw new IllegalStateException("the pipeline of distant land does not compile");
        pass.setPipeline(p);
        pass.setUniform("LandView", view);
        pass.setUniform("LandCut", cut);
        pass.setUniform("LandSlots", slots);
        pass.setUniform("LandLight", Minecraft.getInstance().gameRenderer.lightmap(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
        pass.setUniform("LandBlocks", Minecraft.getInstance().getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS).textureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST, true));
        pass.setIndexBuffer(corners, IndexType.SHORT);
        send(pass, list.size);
        if (twice) send(pass, list.size); // to find out what it costs (LandCost)
    }

    /** The real chunks where somebody looks closely ({@link LandFocus}): first what is solid, then water and glass over it, far to near. */
    void near(RenderPass pass, Land.LandFrame f) {
        for (int part = 0; part < 2; part++) {
            CompiledRenderPipeline p = compiled.get(part == 0 ? NEAR : CLEAR, pass.activeSubpass());
            if (p == null) throw new IllegalStateException("the pipeline of real chunks far away does not compile");
            pass.setPipeline(p);
            pass.setUniform("LandView", view);
            pass.setUniform("LandLight", Minecraft.getInstance().gameRenderer.lightmap(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            pass.setUniform("LandBlocks", Minecraft.getInstance().getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS).textureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST, true));
            pass.setIndexBuffer(corners, IndexType.SHORT);
            for (int i = 0; i < f.closes(); i++) {
                LandFocus.Near n = f.close()[part == 0 ? i : f.closes() - 1 - i];
                GpuBuffer b = (GpuBuffer) (part == 0 ? n.buffer : n.through);
                if (b == null) continue;
                pass.setUniform("LandSlots", b);
                for (int from = 4, all = part == 0 ? n.solids : n.clears; from < all; from += LandList.MOST * 4) pass.drawIndexed(Math.min(LandList.MOST * 4, all - from) / 4 * 6, 1, 0, from, 0);
            }
        }
    }

    /** Whether the graphics card takes so many corners in one buffer. */
    boolean takes(int corners) {
        return corners * 3L <= Integer.toUnsignedLong(RenderSystem.getDevice().getDeviceInfo().limits().maxTexelBufferElements());
    }

    /** Corners of real chunks on the graphics card. */
    Object close(ByteBuffer corners) {
        return RenderSystem.getDevice().createBuffer(() -> "Real chunks far away", GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER | GpuBuffer.USAGE_COPY_DST, corners.duplicate().flip());
    }

    static void free(Object buffer) {
        if (buffer instanceof GpuBuffer b) b.close();
    }

    private void send(RenderPass pass, int n) {
        var info = RenderSystem.getDevice().getDeviceInfo();
        if (info.features().multiDrawDirectInterleaved()) {
            int once = info.limits().maxMultiDrawDirectInterleavedDrawCount();
            for (int at = 0; at < n; at += once) {
                int part = Math.min(once, n - at);
                pass.multiDrawIndexed(mixed.slice(at * 3, part * 3), 1, 0, part);
            }
        } else if (info.features().multiDrawDirectSeparate()) {
            pass.multiDrawIndexed(firsts.slice(0, n), counts.slice(0, n), bases.slice(0, n), n);
        } else {
            for (int i = 0; i < n; i++) pass.drawIndexed(counts.get(i), 1, 0, bases.get(i), 0);
        }
    }

    /** Two triangles for every rectangle. The same numbers serve every draw. */
    private static ByteBuffer corners() {
        ByteBuffer b = MemoryUtil.memAlloc(LandList.MOST * 12);
        for (int q = 0; q < LandList.MOST; q++) {
            int c = q * 4;
            b.putShort((short) c).putShort((short) (c + 1)).putShort((short) (c + 2)).putShort((short) (c + 2)).putShort((short) (c + 3)).putShort((short) c);
        }
        return b.flip();
    }

    void close() {
        for (AutoCloseable c : new AutoCloseable[]{slots, corners, view, cut, compiled}) {
            try {
                if (c != null) c.close();
            } catch (Exception ignored) {
            }
        }
        MemoryUtil.memFree(scratch);
        MemoryUtil.memFree(mixed);
        MemoryUtil.memFree(counts);
        MemoryUtil.memFree(bases);
        MemoryUtil.memFree(firsts);
    }
}
