package rip.antimatter.land;

import com.mojang.blaze3d.systems.RenderSystem;
import rip.antimatter.core.Log;
import rip.antimatter.gpu.CommandEncoder;
import rip.antimatter.gpu.Gpu;
import rip.antimatter.gpu.GpuBuffer;
import rip.antimatter.gpu.GpuDevice;
import rip.antimatter.gpu.GpuFormat;
import rip.antimatter.gpu.GpuTexture;
import rip.antimatter.gpu.MultiDraw;
import rip.antimatter.gpu.OcclusionQuery;
import rip.antimatter.gpu.Pipeline;
import rip.antimatter.gpu.PipelineDesc;
import rip.antimatter.gpu.RenderPass;
import rip.antimatter.gpu.RenderTarget;
import rip.antimatter.machine.Machine;
import rip.antimatter.mixin.distantland.LandLightAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL31C;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

/**
 * Draws distant land on Minecraft 1.21.1. The game's depth is so fine close by that nothing is left of it two thousand
 * blocks away. So the land is drawn with a depth picture of its own, behind everything the game has drawn, and its depth is
 * then written into the game's in the game's own measure.
 */
public final class LandDraw {
    /** Bytes of a page. */
    static final int PAGE = LandMesher.PAGE * 8;
    private static final int VIEW = 160 + LandSkin.PICTURES * 4;
    private final float[] pictures = new float[LandSkin.PICTURES];
    private Object picturesOf;
    private static final float NEAR = 1f, GAME_NEAR = .05f;
    private final LandPool pool = new LandPool(0);
    private final int most;
    private GpuBuffer slots, corners, view, projection, cut, spans;
    private Pipeline land, depth, alone, near, clear;
    private RenderTarget own, picture;
    private GpuTexture ownDepth, pictureColor, pictureDepth;
    /** The game's picture the land is drawn into, by its name. */
    private int gameColor;
    private MultiDraw draws;
    private int cutVersion = -1;
    /** The corners get their numbers from a buffer, see {@link CornerTest}. */
    private static boolean numbered;
    /** Until something of the land was in the picture once: how much of it the last draw has covered, and how often it was nothing in the open. */
    private static boolean seen;
    private OcclusionQuery query;
    private boolean asked;
    private int nothing;
    private static final int PATIENCE = 300;
    private ByteBuffer scratch = MemoryUtil.memAlloc(4096);
    private final Matrix4f p = new Matrix4f();
    private static final ResourceLocation WATER = ResourceLocation.withDefaultNamespace("block/water_still");
    private TextureAtlas blocks;

    public LandDraw() {
        // A sixteenth of the graphics card's memory, 32 to 256 MB; the land seldom needs more than 40.
        long bytes = Machine.vramKb > 0 ? rip.antimatter.plain.Old.clamp(Machine.vramKb * 1024 / 16, 32L << 20, 256L << 20) : 64L << 20;
        most = (int) Math.min(bytes, GL11C.glGetInteger(GL31C.GL_MAX_TEXTURE_BUFFER_SIZE) * 8L) / PAGE;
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
        GpuDevice d = Gpu.device();
        GpuBuffer larger = d.createBuffer("distant land", GpuBuffer.USAGE_COPY_DST | GpuBuffer.USAGE_COPY_SRC, (long) pages * PAGE);
        if (slots != null) {
            d.encoder().copyBuffer(slots, 0, larger, 0, slots.size());
            slots.close();
        }
        slots = larger;
        pool.grow(pages);
        return true;
    }

    void write(int page, int[] data) {
        ByteBuffer b = scratch(data.length * 4);
        b.asIntBuffer().put(data);
        Gpu.device().encoder().writeBuffer(slots, (long) page * PAGE, b);
    }

    private ByteBuffer scratch(int bytes) {
        if (scratch.capacity() < bytes) scratch = MemoryUtil.memRealloc(scratch, Math.max(bytes, scratch.capacity() * 2));
        return scratch.clear().limit(bytes);
    }

    /** What the fog is like: colour, where it begins and ends. */
    record Fog(float r, float g, float b, float start, float end) {
    }

    /** Nobody has seen anything of the land yet. */
    static boolean unseen() {
        return !seen;
    }

    /** Land was drawn into the picture; was anything of it there? {@code open}: the view goes over the land, so something has to be. */
    private void look(GpuDevice d, boolean open) {
        if (!asked) return;
        long n = query.poll();
        if (n < 0) return;
        asked = false;
        if (n > 0) seen = true;
        else if (open && ++nothing == PATIENCE) {
            nothing = 0;
            if (numbered) {
                seen = true;
                Log.warn("Distant land: " + draws.size() + " pieces are drawn and nothing of them is in the picture, also with corner numbers from a buffer. " + d.caps().renderer + ", " + d.caps().version);
            } else {
                Log.warn("Distant land: " + draws.size() + " pieces are drawn and nothing of them is in the picture. Their corners get numbers from a buffer now. " + d.caps().renderer + ", " + d.caps().version);
                numbered = true;
                close(land, depth, alone, near, clear);
                land = null;
            }
        }
        if (seen) {
            close(query);
            query = null;
        }
    }

    /** Into the game's picture, behind everything that is in it. */
    void draw(Land.LandFrame f, Matrix4fc turn, Matrix4fc game, double x, double y, double z, double perBlock, Fog fog, boolean open) {
        GpuDevice d = Gpu.device();
        CommandEncoder e = d.encoder();
        look(d, open);
        make(d);
        var game0 = Minecraft.getInstance().getMainRenderTarget();
        RenderTarget main = d.vanillaTarget(game0);
        if (own == null || own.width() != main.width() || own.height() != main.height() || gameColor != game0.getColorTextureId()) target(d, main, game0.getColorTextureId());
        write(e, f, turn, game, x, y, z, perBlock, fog);
        RenderPass pass = e.beginPass(own, 0, 0, own.width(), own.height(), CommandEncoder.CLEAR_DEPTH, 0, 0, 0, 0, 1);
        pass.setPipeline(land);
        bind(d, pass);
        pass.setTexture(6, d.guest().borrowTexture2D(game0.getDepthTextureId(), GpuFormat.DEPTH_VANILLA, main.width(), main.height()), RenderPass.Sampler.NEAREST_CLAMP);
        boolean ask = !seen && !asked && draws.size() >= 8;
        if (ask) {
            if (query == null) query = d.createOcclusionQuery();
            pass.beginQuery(query);
        }
        if (numbered || !CornerTest.LAB.equals("blind")) pass.multiDrawIndexed(draws);
        if (ask) {
            pass.endQuery();
            asked = true;
        }
        if (f.twice()) pass.multiDrawIndexed(draws);
        near(d, pass, f, game0.getDepthTextureId(), main);
        pass.end();
        pass = e.beginPass(main);
        pass.setPipeline(depth);
        pass.setUniformBuffer(0, spans, 0, 16);
        pass.setTexture(1, ownDepth, RenderPass.Sampler.NEAREST_CLAMP);
        pass.draw(0, 3);
        pass.end();
    }

    /** The real chunks where somebody looks closely ({@link LandFocus}): first what is solid, then water and glass over it. */
    private void near(GpuDevice d, RenderPass pass, Land.LandFrame f, int gameDepth, RenderTarget main) {
        if (f.closes() == 0) return;
        for (int part = 0; part < 2; part++) {
            pass.setPipeline(part == 0 ? near : clear);
            pass.setUniformBuffer(0, projection, 0, 64);
            pass.setUniformBuffer(1, view, 0, VIEW);
            pass.setTexture(3, d.guest().borrowTexture2D(((LandLightAccess) Minecraft.getInstance().gameRenderer.lightTexture()).antimatter$texture().getId(), GpuFormat.RGBA8, 16, 16), RenderPass.Sampler.LINEAR_CLAMP);
            pass.setTexture(4, d.guest().borrowTexture2D(blocks.getId(), GpuFormat.RGBA8, 16, 16), RenderPass.Sampler.OWNERS);
            pass.setTexture(5, d.guest().borrowTexture2D(gameDepth, GpuFormat.DEPTH_VANILLA, main.width(), main.height()), RenderPass.Sampler.NEAREST_CLAMP);
            pass.setIndexBuffer(corners, RenderPass.IndexType.U16);
            // Far to near for what one sees through.
            for (int i = 0; i < f.closes(); i++) {
                LandFocus.Near n = f.close()[part == 0 ? i : f.closes() - 1 - i];
                GpuBuffer b = (GpuBuffer) (part == 0 ? n.buffer : n.through);
                if (b == null) continue;
                pass.setTexelBuffer(2, b, PipelineDesc.TexelFormat.RG32UI);
                for (int from = 4, all = part == 0 ? n.solids : n.clears; from < all; from += LandList.MOST * 4) pass.drawIndexed(Math.min(LandList.MOST * 4, all - from) / 4 * 6, 0, from);
            }
        }
    }

    /** Whether the graphics card takes so many corners in one buffer. */
    boolean takes(int corners) {
        return corners * 3L <= GL11C.glGetInteger(GL31C.GL_MAX_TEXTURE_BUFFER_SIZE);
    }

    /** Corners of real chunks on the graphics card. */
    Object close(ByteBuffer corners) {
        return Gpu.device().createBuffer("land close", GpuBuffer.USAGE_COPY_DST, corners.duplicate().flip());
    }

    static void free(Object buffer) {
        if (buffer instanceof GpuBuffer b) b.close();
    }

    /** Into a picture of its own, for a shader pack that knows nothing of distant land: the add-on puts it behind the pack's. */
    int[] picture(Land.LandFrame f, Matrix4fc turn, Matrix4fc game, double x, double y, double z, double perBlock) {
        GpuDevice d = Gpu.device();
        CommandEncoder e = d.encoder();
        make(d);
        var main = Minecraft.getInstance().getMainRenderTarget();
        if (picture == null || picture.width() != main.width || picture.height() != main.height) {
            close(picture, pictureColor, pictureDepth);
            pictureColor = d.createTexture("land picture", GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING, GpuFormat.RGBA8, main.width, main.height);
            pictureDepth = d.createTexture("land picture depth", GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING, GpuFormat.DEPTH32F, main.width, main.height);
            picture = d.createTarget("land picture", pictureColor, pictureDepth);
        }
        // The pack's own fog comes over it later.
        write(e, f, turn, game, x, y, z, perBlock, new Fog(0, 0, 0, 1e9f, 2e9f));
        RenderPass pass = e.beginPass(picture, 0, 0, main.width, main.height, CommandEncoder.CLEAR_DEPTH | CommandEncoder.CLEAR_COLOR, 0, 0, 0, 0, 1);
        pass.setPipeline(alone);
        bind(d, pass);
        pass.multiDrawIndexed(draws);
        if (f.twice()) pass.multiDrawIndexed(draws);
        pass.end();
        return new int[]{d.guest().nameOf(pictureColor), d.guest().nameOf(pictureDepth)};
    }

    private void bind(GpuDevice d, RenderPass pass) {
        int light = ((LandLightAccess) Minecraft.getInstance().gameRenderer.lightTexture()).antimatter$texture().getId();
        pass.setUniformBuffer(0, projection, 0, 64);
        pass.setUniformBuffer(1, view, 0, VIEW);
        pass.setUniformBuffer(2, cut, 0, LandMask.BYTES);
        pass.setTexelBuffer(3, slots, PipelineDesc.TexelFormat.RG32UI);
        pass.setTexture(4, d.guest().borrowTexture2D(light, GpuFormat.RGBA8, 16, 16), RenderPass.Sampler.LINEAR_CLAMP);
        pass.setTexture(5, d.guest().borrowTexture2D(blocks.getId(), GpuFormat.RGBA8, 16, 16), RenderPass.Sampler.OWNERS);
        pass.setIndexBuffer(corners, RenderPass.IndexType.U16);
    }

    private static float far() {
        return Math.max(1024, Land.end()) * 1.5f;
    }

    /** The game's own projection (with its bobbing), only near and far are the land's. */
    static void farther(Matrix4f p) {
        float far = far(), a = (far + NEAR) / (far - NEAR), b = -2 * far * NEAR / (far - NEAR);
        p.m02(p.m03() * a).m12(p.m13() * a).m22(p.m23() * a).m32(p.m33() * a + b);
    }

    private void write(CommandEncoder e, Land.LandFrame f, Matrix4fc turn, Matrix4fc game, double x, double y, double z, double perBlock, Fog fog) {
        // The game's own way to say how its blocks are looked at: whoever uses them next says it again.
        blocks = Minecraft.getInstance().getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS);
        blocks.setFilter(false, true);
        TextureAtlasSprite water = blocks.getSprite(WATER);
        float far = far();
        farther(p.set(game));
        e.writeBuffer(projection, 0, p.get(scratch(64)));
        ByteBuffer v = scratch(VIEW);
        turn.get(0, v);
        int bx = (int) Math.floor(x), by = (int) Math.floor(y), bz = (int) Math.floor(z);
        v.putInt(64, bx).putInt(68, by).putInt(72, bz).putInt(76, f.sky());
        v.putFloat(80, (float) (x - bx)).putFloat(84, (float) (y - by)).putFloat(88, (float) (z - bz)).putFloat(92, (float) (1 / perBlock));
        v.putFloat(96, fog.r).putFloat(100, fog.g).putFloat(104, fog.b).putFloat(108, 1);
        v.putFloat(112, fog.start).putFloat(116, fog.end).putFloat(120, fog.start).putFloat(124, fog.end);
        v.putFloat(128, water.getU0()).putFloat(132, water.getV0()).putFloat(136, water.getU1() - water.getU0()).putFloat(140, water.getV1() - water.getV0());
        v.putFloat(144, GAME_NEAR).putFloat(148, Minecraft.getInstance().gameRenderer.getDepthFar()).putFloat(152, f.pictures() ? 1 : 0).putFloat(156, 0);
        if (picturesOf != LandWorld.picturesOf()) {
            picturesOf = LandWorld.picturesOf();
            LandWorld.pictures(pictures);
        }
        for (int i = 0; i < pictures.length; i++) v.putFloat(160 + i * 4, pictures[i]);
        e.writeBuffer(view, 0, v);
        if (cutVersion != f.mask().version()) {
            cutVersion = f.mask().version();
            ByteBuffer c = scratch(LandMask.BYTES);
            f.mask().write(c);
            e.writeBuffer(cut, 0, c);
        }
        v = scratch(16);
        v.putFloat(0, NEAR).putFloat(4, far).putFloat(8, GAME_NEAR).putFloat(12, Minecraft.getInstance().gameRenderer.getDepthFar());
        e.writeBuffer(spans, 0, v);

        LandList list = f.list();
        draws.clear();
        for (int i = 0; i < list.size; i++) draws.add(list.count[i] * 6, 0, list.first[i] * 4);
    }

    private void make(GpuDevice d) {
        if (land != null) return;
        if (view == null) buffers(d);
        if (!numbered) numbered = !CornerTest.passes(d, corners);
        depth = d.createPipeline(PipelineDesc.of("distant land depth", "land_depth").uniformBuffer("LandSpans").sampler("LandDepth").colorMask(0).depth(PipelineDesc.CompareOp.LESS, true).numbered(numbered));
        alone = d.createPipeline(described("distant land alone", "land"));
        near = d.createPipeline(real("real chunks far away"));
        clear = d.createPipeline(real("water far away").blend(PipelineDesc.Blend.TRANSLUCENT).depth(PipelineDesc.CompareOp.LESS_EQUAL, false));
        land = d.createPipeline(described("distant land", "land_behind").sampler("GameDepth"));
    }

    private void buffers(GpuDevice d) {
        view = d.createBuffer("land view", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, VIEW);
        projection = d.createBuffer("land projection", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, 64);
        cut = d.createBuffer("land cut", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, LandMask.BYTES);
        spans = d.createBuffer("land spans", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, 16);
        ByteBuffer i = corners();
        corners = d.createBuffer("land corners", GpuBuffer.USAGE_INDEX | GpuBuffer.USAGE_COPY_DST, i);
        MemoryUtil.memFree(i);
        draws = new MultiDraw(2048);
    }

    private static PipelineDesc described(String name, String fragment) {
        return PipelineDesc.of(name, "land", fragment).uniformBuffer("Projection").uniformBuffer("LandView").uniformBuffer("LandCut").texelBuffer("LandSlots").sampler("LandLight").sampler("LandBlocks")
                .cull(true).depth(PipelineDesc.CompareOp.LESS_EQUAL, true).numbered(numbered);
    }

    private static PipelineDesc real(String name) {
        return PipelineDesc.of(name, "land_close", "land_close_behind").uniformBuffer("Projection").uniformBuffer("LandView").texelBuffer("LandSlots").sampler("LandLight").sampler("LandBlocks").sampler("GameDepth")
                .cull(true).depth(PipelineDesc.CompareOp.LESS_EQUAL, true).numbered(numbered);
    }

    /** Two triangles for every rectangle. The same numbers serve every draw. */
    static ByteBuffer corners() {
        ByteBuffer b = MemoryUtil.memAlloc(LandList.MOST * 12);
        for (int q = 0; q < LandList.MOST; q++) {
            int c = q * 4;
            b.putShort((short) c).putShort((short) (c + 1)).putShort((short) (c + 2)).putShort((short) (c + 2)).putShort((short) (c + 3)).putShort((short) c);
        }
        return b.flip();
    }

    private void target(GpuDevice d, RenderTarget main, int color) {
        close(own, ownDepth);
        gameColor = color;
        ownDepth = d.createTexture("land depth", GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING, GpuFormat.DEPTH32F, main.width(), main.height());
        own = d.createTarget("distant land", d.guest().borrowTexture2D(color, GpuFormat.RGBA8, main.width(), main.height()), ownDepth);
    }

    void close() {
        close(slots, corners, view, projection, cut, spans, own, ownDepth, picture, pictureColor, pictureDepth, draws, land, depth, alone, near, clear, query);
        MemoryUtil.memFree(scratch);
    }

    private static void close(AutoCloseable... all) {
        for (AutoCloseable c : all) {
            try {
                if (c != null) c.close();
            } catch (Exception ignored) {
            }
        }
    }

    static Fog fog(float start, float end) {
        float[] c = RenderSystem.getShaderFogColor();
        return new Fog(c[0], c[1], c[2], start, end);
    }
}
