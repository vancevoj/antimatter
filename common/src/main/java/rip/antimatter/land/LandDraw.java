package rip.antimatter.land;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.shaders.ShaderSource;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.vertex.VertexFormat.IndexType;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.textures.TextureFormat;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.textures.FilterMode;
import rip.antimatter.machine.Machine;
import rip.antimatter.scale.Own;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.OptionalDouble;
import java.util.OptionalInt;

/**
 * Draws distant land on Minecraft 1.21.11. The game's depth is so fine close by that nothing is left of it two thousand blocks away. So the land is drawn with a
 * depth picture of its own, behind everything the game has drawn, and its depth is then written into the game's in the game's own measure.
 */
public final class LandDraw {
    /** Bytes of a page. */
    static final int PAGE = LandMesher.PAGE * 8;
    private static final int VIEW = 160 + LandSkin.PICTURES * 4;
    private final float[] pictures = new float[LandSkin.PICTURES];
    private Object picturesOf;
    private static final float NEAR = 1f, GAME_NEAR = .05f;
    private static final ShaderSource TEXTS = (id, type) -> Own.text(id.getPath(), type);
    private static final RenderPipeline LAND = base("land", "land_behind", false).withDepthWrite(true).withoutBlend().build();
    /** Real chunks far away: what is solid, and water and glass over it. */
    private static final RenderPipeline SOLID = base("land_close", "land_close_behind", true).withDepthWrite(true).withoutBlend().build(),
            CLEAR = base("land_close", "land_close_behind", true).withLocation(Own.id("land_clear")).withDepthWrite(false).withBlend(BlendFunction.TRANSLUCENT).build();
    private static final RenderPipeline DEPTH = RenderPipeline.builder().withLocation(Own.id("land_depth")).withVertexShader(Own.id("land_depth")).withFragmentShader(Own.id("land_depth"))
            .withUniform("LandSpans", UniformType.UNIFORM_BUFFER).withSampler("LandDepth").withVertexFormat(DefaultVertexFormat.EMPTY, VertexFormat.Mode.TRIANGLES).withCull(false).withoutBlend()
            .withColorWrite(false).withDepthWrite(true).withDepthTestFunction(DepthTestFunction.LESS_DEPTH_TEST).build();

    private static RenderPipeline.Builder base(String vertex, String fragment, boolean real) {
        RenderPipeline.Builder b = RenderPipeline.builder().withLocation(Own.id(fragment)).withVertexShader(Own.id(vertex)).withFragmentShader(Own.id(fragment))
                .withUniform("Projection", UniformType.UNIFORM_BUFFER).withUniform("LandView", UniformType.UNIFORM_BUFFER).withUniform("LandSlots", UniformType.TEXEL_BUFFER, TextureFormat.RGBA8)
                .withSampler("LandLight").withSampler("LandBlocks").withSampler("GameDepth")
                .withVertexFormat(DefaultVertexFormat.EMPTY, VertexFormat.Mode.TRIANGLES).withCull(true).withDepthTestFunction(DepthTestFunction.LEQUAL_DEPTH_TEST);
        return real ? b : b.withUniform("LandCut", UniformType.UNIFORM_BUFFER);
    }

    /** What the fog is like: colour, where it begins and ends, for the edge of the land and for the haze of the air. */
    record Fog(float r, float g, float b, float start, float end, float from, float to) {
    }

    private final LandPool pool = new LandPool(0);
    private final int most;
    private GpuBuffer slots, corners, view, cut, projection, spans;
    private GpuTexture own;
    private GpuTextureView ownView;
    private final Matrix4f p = new Matrix4f();
    private int cutVersion = -1;
    private ByteBuffer scratch = MemoryUtil.memAlloc(4096);

    public LandDraw() {
        // A sixteenth of the graphics card's memory, 32 to 256 MB; the land seldom needs more than 40.
        long bytes = Machine.vramKb > 0 ? Math.clamp(Machine.vramKb * 1024 / 16, 32L << 20, 256L << 20) : 64L << 20;
        most = (int) (Math.min(bytes, LandLimit.elements() * 4) / PAGE);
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

    private static float far() {
        return Math.max(1024, Land.end()) * 1.5f;
    }

    /** The game's own projection (with its bobbing), only near and far are the land's. */
    static void farther(Matrix4f p) {
        float far = far(), a = (far + NEAR) / (far - NEAR), b = -2 * far * NEAR / (far - NEAR);
        p.m02(p.m03() * a).m12(p.m13() * a).m22(p.m23() * a).m32(p.m33() * a + b);
    }

    /** Into the game's picture, behind everything that is in it. */
    void draw(Land.LandFrame f, Matrix4fc turn, Matrix4fc game, double x, double y, double z, double perBlock, Fog fog) {
        RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
        make(main);
        write(f, turn, game, x, y, z, perBlock, fog);
        for (RenderPipeline p : new RenderPipeline[]{LAND, SOLID, CLEAR, DEPTH}) Own.ready(p, TEXTS);
        GpuTextureView light = Minecraft.getInstance().gameRenderer.lightTexture().getTextureView(), blocks = Minecraft.getInstance().getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS).getTextureView();
        try (RenderPass pass = encoder().createRenderPass(() -> "Distant land", main.getColorTextureView(), OptionalInt.empty(), ownView, OptionalDouble.of(1))) {
            LandList list = f.list();
            if (list.size > 0) {
                begin(pass, LAND, light, blocks, main);
                pass.setUniform("LandCut", cut);
                pass.setUniform("LandSlots", slots);
                for (int again = f.twice() ? 2 : 1; again > 0; again--) // twice: to find out what it costs (LandCost)
                    for (int i = 0; i < list.size; i++) pass.drawIndexed(list.first[i] * 4, 0, list.count[i] * 6, 1);
            }
            near(pass, f, light, blocks, main);
        }
        try (RenderPass pass = encoder().createRenderPass(() -> "Depth of distant land", main.getColorTextureView(), OptionalInt.empty(), main.getDepthTextureView(), OptionalDouble.empty())) {
            pass.setPipeline(DEPTH);
            pass.setUniform("LandSpans", spans);
            pass.bindTexture("LandDepth", ownView, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            pass.draw(0, 3);
        }
    }

    private void begin(RenderPass pass, RenderPipeline p, GpuTextureView light, GpuTextureView blocks, RenderTarget main) {
        pass.setPipeline(p);
        pass.setUniform("Projection", projection);
        pass.setUniform("LandView", view);
        pass.bindTexture("LandLight", light, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
        pass.bindTexture("LandBlocks", blocks, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST, true));
        pass.bindTexture("GameDepth", main.getDepthTextureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
        pass.setIndexBuffer(corners, IndexType.SHORT);
    }

    /** The real chunks where somebody looks closely ({@link LandFocus}): first what is solid, then water and glass over it, far to near. */
    private void near(RenderPass pass, Land.LandFrame f, GpuTextureView light, GpuTextureView blocks, RenderTarget main) {
        if (f.closes() == 0) return;
        for (int part = 0; part < 2; part++) {
            begin(pass, part == 0 ? SOLID : CLEAR, light, blocks, main);
            for (int i = 0; i < f.closes(); i++) {
                LandFocus.Near n = f.close()[part == 0 ? i : f.closes() - 1 - i];
                GpuBuffer b = (GpuBuffer) (part == 0 ? n.buffer : n.through);
                if (b == null) continue;
                pass.setUniform("LandSlots", b);
                for (int from = 4, all = part == 0 ? n.solids : n.clears; from < all; from += LandList.MOST * 4) pass.drawIndexed(from, 0, Math.min(LandList.MOST * 4, all - from) / 4 * 6, 1);
            }
        }
    }

    private void make(RenderTarget main) {
        var d = RenderSystem.getDevice();
        if (view == null) {
            view = d.createBuffer(() -> "Land view", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, VIEW);
            projection = d.createBuffer(() -> "Land projection", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, 64);
            spans = d.createBuffer(() -> "Land spans", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, 16);
            cut = d.createBuffer(() -> "Land cut", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, LandMask.BYTES);
            ByteBuffer i = corners();
            corners = d.createBuffer(() -> "Land corners", GpuBuffer.USAGE_INDEX | GpuBuffer.USAGE_COPY_DST, i);
            MemoryUtil.memFree(i);
        }
        if (own != null && own.getWidth(0) == main.width && own.getHeight(0) == main.height) return;
        if (own != null) {
            ownView.close();
            own.close();
        }
        own = d.createTexture(() -> "Land depth", GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING, TextureFormat.DEPTH32, main.width, main.height, 1, 1);
        ownView = d.createTextureView(own);
    }

    private void write(Land.LandFrame f, Matrix4fc turn, Matrix4fc game, double x, double y, double z, double perBlock, Fog fog) {
        farther(p.set(game));
        encoder().writeToBuffer(projection.slice(), p.get(scratch(64)));
        ByteBuffer v = scratch(VIEW);
        turn.get(0, v);
        int bx = (int) Math.floor(x), by = (int) Math.floor(y), bz = (int) Math.floor(z);
        v.putInt(64, bx).putInt(68, by).putInt(72, bz).putInt(76, f.sky());
        v.putFloat(80, (float) (x - bx)).putFloat(84, (float) (y - by)).putFloat(88, (float) (z - bz)).putFloat(92, (float) (1 / perBlock));
        v.putFloat(96, fog.r).putFloat(100, fog.g).putFloat(104, fog.b).putFloat(108, 1);
        v.putFloat(112, fog.start).putFloat(116, fog.end).putFloat(120, fog.from).putFloat(124, fog.to);
        TextureAtlasSprite water = Minecraft.getInstance().getAtlasManager().getAtlasOrThrow(net.minecraft.data.AtlasIds.BLOCKS).getSprite(WATER);
        v.putFloat(128, water.getU0()).putFloat(132, water.getV0()).putFloat(136, water.getU1() - water.getU0()).putFloat(140, water.getV1() - water.getV0());
        float gameFar = Minecraft.getInstance().gameRenderer.getDepthFar();
        v.putFloat(144, GAME_NEAR).putFloat(148, gameFar).putFloat(152, f.pictures() ? 1 : 0).putFloat(156, 0);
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
        v = scratch(16);
        v.putFloat(0, NEAR).putFloat(4, far()).putFloat(8, GAME_NEAR).putFloat(12, gameFar);
        encoder().writeToBuffer(spans.slice(), v);
    }

    private static final Identifier WATER = Identifier.withDefaultNamespace("block/water_still");

    /** Whether the graphics card takes so many corners in one buffer. */
    boolean takes(int corners) {
        return corners * 6L <= LandLimit.elements();
    }

    /** Corners of real chunks on the graphics card. */
    Object close(ByteBuffer corners) {
        return RenderSystem.getDevice().createBuffer(() -> "Real chunks far away", GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER | GpuBuffer.USAGE_COPY_DST, corners.duplicate().flip());
    }

    static void free(Object buffer) {
        if (buffer instanceof GpuBuffer b) b.close();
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
        for (AutoCloseable c : new AutoCloseable[]{slots, corners, view, cut, projection, spans, ownView, own}) {
            try {
                if (c != null) c.close();
            } catch (Exception ignored) {
            }
        }
        MemoryUtil.memFree(scratch);
    }
}
