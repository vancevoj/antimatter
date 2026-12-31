package ee.vance.antimatter.fx;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.ForeignPatches;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.SimpleTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL12C;
import org.lwjgl.opengl.GL14C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL21C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL32C;

import java.nio.ByteBuffer;
import java.util.Locale;
import java.util.Optional;

/**
 * Clouds ({@code render.clouds}, T1): vanilla's cloud mesh, state machine and passes with four cuts.
 *
 * <ul>
 *   <li>Faces no pixel of which can survive are left out of the mesh. The cloud shader throws away every fragment whose
 *       texel alpha times 0.8 is under 0.1; a face whose texture footprint (its UV range, padded by 1/16 texel on each
 *       side, wrapped as the texture wraps) holds only texels of alpha 0 is thrown away whole, in both passes, so it
 *       never writes depth or colour. On vanilla's texture that is about 40% of the cloud sides. The kept faces are
 *       vanilla's quads, byte for byte, in vanilla's order.</li>
 *   <li>Fancy clouds' colour pass tests depth for equality with the depth pass and writes no depth. After the depth
 *       pass every pixel holds the nearest surviving cloud fragment (or the scene); the colour pass reruns the same
 *       fragments, so any fragment that passes vanilla's less-or-equal test has exactly that depth and writing it changes
 *       nothing, and any nearer one is a discarded one. Equality lets the GPU reject the cloud's hidden and clear
 *       fragments before shading them. Only while depth writes are on when the clouds start (vanilla's depth pass
 *       writes nothing otherwise, and then the colour pass is left as vanilla's).</li>
 *   <li>Faces that always have another cloud face in front of them are left out: the clouds are one layer of closed boxes,
 *       and whoever is below it looks at undersides and at sides that border on a clear cell and face the camera, whoever
 *       is above it at tops and such sides. Sides between two cloud cells, sides that face away and the tops from below
 *       are hidden by the depth pass. Left out are whole faces of vanilla's only (8 cells long); the others stay as they
 *       are, because the fog is worked out at their corners. What changes: single pixels where vanilla lets such a face
 *       shine through at an edge (equal depth, or a side that stands out of the top by a thousandth of a block), dots in
 *       an even area that come and go; they are gone. Not inside the layer or close to it, not while depth writes are
 *       off, and only with a cloud texture of vanilla's size whose texels are clear or solid.</li>
 *   <li>Both passes share one state setup and one shader bind (vanilla clears and sets up the whole render type and
 *       rebinds the shader between them); the state they draw with and the state left behind are vanilla's.</li>
 * </ul>
 * The cloud cell, colour and type state machine is vanilla's own fields, so the decisions when to rebuild are vanilla's
 * whichever path runs; every build (vanilla's or ours) is recorded, and a path that takes over rebuilds its mesh from the
 * record. Steps aside (vanilla draws) for Sodium, Iris and other mods that patch the clouds, resource packs that replace
 * the cloud shader, a cloud texture that is not a plain loaded image, a non-finite shader colour, and while a resource
 * reload runs (the texture is read again after it).
 */
public final class Clouds {
    private static final ResourceLocation TEX = ResourceLocation.withDefaultNamespace("textures/environment/clouds.png");
    private static final ResourceLocation[] SHADER_FILES = {
            ResourceLocation.withDefaultNamespace("shaders/core/position_tex_color_normal.json"),
            ResourceLocation.withDefaultNamespace("shaders/core/position_tex_color_normal.vsh"),
            ResourceLocation.withDefaultNamespace("shaders/core/position_tex_color_normal.fsh"),
            ResourceLocation.withDefaultNamespace("shaders/include/fog.glsl")};
    /** Footprint padding in texels: far more than any UV interpolation error, less than a texel. */
    private static final double PAD = 1.0 / 16.0;

    // the last build, by either path
    private static int gen;
    private static boolean recorded;
    private static double rx;
    private static double ry;
    private static double rz;
    private static Vec3 rcol = Vec3.ZERO;
    private static boolean rfancy;
    /** Build generation vanilla's own buffer holds (-1: none or unknown). */
    private static int vanillaGen = -1;
    private static boolean rebuildingVanilla;

    private static VertexBuffer buf;
    private static int bufGen = -1;
    /** The mesh has every face, also those that others hide. */
    private static boolean bufFull;
    private static int bufQuads;

    // texture footprint table
    private static byte[] opaque;
    /** Every texel is clear or solid, and one texel is one cell: what hides what can be read off the texture. */
    private static boolean boxes;
    private static int tw;
    private static int th;
    private static int wrapS;
    private static int wrapT;
    private static boolean checksDirty = true;
    private static boolean checksOk;
    private static String stepAside = "";

    private static boolean prepared;
    private static boolean usable;

    private static java.lang.reflect.Field depthMaskField;
    private static Object depthState;
    private static boolean depthLooked;

    // stats
    private static long frames;
    private static long vanillaFrames;
    private static long builds;
    private static long ourBuilds;
    private static long vanillaRebuilds;
    private static long texReads;
    private static int lastAll;
    private static int lastKept;
    private static long equalPasses;

    private Clouds() {
    }

    /** Whether this frame's clouds take our path (false: vanilla's code runs). */
    public static boolean use(Minecraft mc) {
        if (!Feature.CLOUDS.on()) {
            return false;
        }
        if (!prepared) {
            prepared = true;
            String foreign = null;
            for (String m : new String[]{"renderClouds", "buildClouds"}) {
                String f = ForeignPatches.touching("net/minecraft/client/renderer/LevelRenderer", m);
                if (f != null) {
                    foreign = (foreign == null ? "" : foreign + " ") + f;
                }
            }
            if (foreign != null) {
                Guard.disable(Feature.CLOUDS, "other mods patch the clouds: " + foreign);
                return false;
            }
            usable = true;
            Log.info("Clouds: on");
        }
        if (!usable) {
            return false;
        }
        if (mc.getOverlay() != null) {
            checksDirty = true; // a resource reload: shaders and texture are looked at again after it
            dropRead();
            vanillaFrames++;
            return false;
        }
        float a = RenderSystem.getShaderColor()[3];
        if (!Float.isFinite(a)) {
            vanillaFrames++;
            return false; // 0 times infinity is not 0: clear texels would not be discarded
        }
        if (checksDirty) {
            checksDirty = false;
            checksOk = false;
            dropRead();
            if (checks(mc)) {
                reading = true; // vanilla draws until the texture read lands
            } else {
                Log.info("Clouds: vanilla draws them (" + stepAside + ")");
            }
        }
        if (reading) {
            int r = pollRead();
            if (r != READ_PENDING) {
                reading = false;
                checksOk = r == READ_OK;
                bufGen = -1; // the texture may have changed: our mesh is rebuilt from the last build's record
                if (!checksOk) {
                    Log.info("Clouds: vanilla draws them (" + stepAside + ")");
                }
            }
        }
        if (!checksOk) {
            vanillaFrames++;
        }
        return checksOk;
    }

    /** Shader files and texture class checked, the texture read started. False: vanilla's clouds (stepAside says why). */
    private static boolean checks(Minecraft mc) {
        for (ResourceLocation loc : SHADER_FILES) {
            Optional<Resource> r = mc.getResourceManager().getResource(loc);
            if (r.isEmpty() || !"vanilla".equals(r.get().sourcePackId())) {
                stepAside = loc + " comes from " + r.map(Resource::sourcePackId).orElse("nowhere");
                return false;
            }
        }
        AbstractTexture t = mc.getTextureManager().getTexture(TEX);
        if (t.getClass() != SimpleTexture.class) {
            stepAside = "the cloud texture is a " + t.getClass().getName();
            return false;
        }
        return startRead(t.getId());
    }

    // The texture read runs on the GPU's own timeline: a copy into a pixel pack buffer and a fence, then the buffer is
    // read once the fence has passed (a later frame). A direct glGetTexImage into memory waits for everything the GPU
    // has queued: on a slow iGPU with the first world frame in flight that was the render thread's longest stall.
    private static final int READ_PENDING = 0;
    private static final int READ_OK = 1;
    private static final int READ_FAILED = 2;
    /** A read that has not landed after this long gives up: the clouds stay vanilla's for the session. */
    private static final long READ_LIMIT_NS = 10_000L * 1_000_000L;
    private static boolean reading;
    private static int readPbo;
    private static long readFence;
    private static long readStart;
    private static boolean readFlushed;
    private static int readW;
    private static int readH;
    private static int readS;
    private static int readT;

    /** The cloud texture as the GPU samples it: level 0, its size and wrap modes. Starts a copy; never waits. */
    private static boolean startRead(int id) {
        texReads++;
        int prev = GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D);
        int pack = GL11C.glGetInteger(GL21C.GL_PIXEL_PACK_BUFFER_BINDING);
        int align = GL11C.glGetInteger(GL11C.GL_PACK_ALIGNMENT);
        int rowLength = GL11C.glGetInteger(GL11C.GL_PACK_ROW_LENGTH);
        int skipPixels = GL11C.glGetInteger(GL11C.GL_PACK_SKIP_PIXELS);
        int skipRows = GL11C.glGetInteger(GL11C.GL_PACK_SKIP_ROWS);
        try {
            GlStateManager._pixelStore(GL11C.GL_PACK_ALIGNMENT, 4);
            GlStateManager._pixelStore(GL11C.GL_PACK_ROW_LENGTH, 0);
            GlStateManager._pixelStore(GL11C.GL_PACK_SKIP_PIXELS, 0);
            GlStateManager._pixelStore(GL11C.GL_PACK_SKIP_ROWS, 0);
            GlStateManager._bindTexture(id);
            int w = GL11C.glGetTexLevelParameteri(GL11C.GL_TEXTURE_2D, 0, GL11C.GL_TEXTURE_WIDTH);
            int h = GL11C.glGetTexLevelParameteri(GL11C.GL_TEXTURE_2D, 0, GL11C.GL_TEXTURE_HEIGHT);
            int s = GL11C.glGetTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_WRAP_S);
            int t = GL11C.glGetTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_WRAP_T);
            if (w <= 0 || h <= 0 || w > 8192 || h > 8192 || !knownWrap(s) || !knownWrap(t)) {
                stepAside = "cloud texture " + w + "x" + h + ", wrap " + s + "/" + t;
                return false;
            }
            readPbo = GL15C.glGenBuffers();
            GlStateManager._glBindBuffer(GL21C.GL_PIXEL_PACK_BUFFER, readPbo);
            GL15C.glBufferData(GL21C.GL_PIXEL_PACK_BUFFER, (long) w * h * 4, GL15C.GL_STREAM_READ);
            GL11C.glGetTexImage(GL11C.GL_TEXTURE_2D, 0, GL11C.GL_RGBA, GL11C.GL_UNSIGNED_BYTE, 0L);
            readFence = GL32C.glFenceSync(GL32C.GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
            readFlushed = false;
            readStart = System.nanoTime();
            readW = w;
            readH = h;
            readS = s;
            readT = t;
            return true;
        } catch (Throwable e) {
            stepAside = "cloud texture not readable: " + e;
            dropRead();
            return false;
        } finally {
            GlStateManager._bindTexture(prev);
            GlStateManager._glBindBuffer(GL21C.GL_PIXEL_PACK_BUFFER, pack);
            GlStateManager._pixelStore(GL11C.GL_PACK_ALIGNMENT, align);
            GlStateManager._pixelStore(GL11C.GL_PACK_ROW_LENGTH, rowLength);
            GlStateManager._pixelStore(GL11C.GL_PACK_SKIP_PIXELS, skipPixels);
            GlStateManager._pixelStore(GL11C.GL_PACK_SKIP_ROWS, skipRows);
        }
    }

    /** The read started by startRead: pending (never waits), read and checked, or failed (stepAside says why). */
    private static int pollRead() {
        int st = GL32C.glClientWaitSync(readFence, readFlushed ? 0 : GL32C.GL_SYNC_FLUSH_COMMANDS_BIT, 0L);
        readFlushed = true;
        if (st == GL32C.GL_TIMEOUT_EXPIRED) {
            long waited = System.nanoTime() - readStart;
            if (waited < READ_LIMIT_NS) {
                return READ_PENDING;
            }
            dropRead();
            stepAside = String.format(Locale.ROOT, "the GPU did not finish the cloud texture read in %.0f s", waited / 1e9);
            Guard.fail(Feature.CLOUDS, new IllegalStateException(stepAside));
            return READ_FAILED;
        }
        if (st == GL32C.GL_WAIT_FAILED) {
            dropRead();
            stepAside = "cloud texture read: fence wait failed";
            return READ_FAILED;
        }
        int pack = GL11C.glGetInteger(GL21C.GL_PIXEL_PACK_BUFFER_BINDING);
        try {
            int w = readW;
            int h = readH;
            GlStateManager._glBindBuffer(GL21C.GL_PIXEL_PACK_BUFFER, readPbo);
            ByteBuffer data = GL30C.glMapBufferRange(GL21C.GL_PIXEL_PACK_BUFFER, 0, (long) w * h * 4, GL30C.GL_MAP_READ_BIT);
            if (data == null) {
                stepAside = "cloud texture read: buffer not mappable";
                return READ_FAILED;
            }
            byte[] o = new byte[w * h];
            int clear = 0;
            boolean plain = w == 256 && h == 256 && readS == GL11C.GL_REPEAT && readT == GL11C.GL_REPEAT;
            for (int i = 0; i < w * h; i++) {
                byte alpha = data.get(i * 4 + 3);
                plain &= alpha == 0 || alpha == -1;
                o[i] = alpha != 0 ? (byte) 1 : 0;
                clear += 1 - o[i];
            }
            GL15C.glUnmapBuffer(GL21C.GL_PIXEL_PACK_BUFFER);
            opaque = o;
            boxes = plain;
            tw = w;
            th = h;
            wrapS = readS;
            wrapT = readT;
            Log.info(String.format(Locale.ROOT, "Clouds: texture %dx%d, %.1f%% clear texels, wrap %s/%s (read in %.1f ms)", w, h,
                    100.0 * clear / (w * h), wrapName(wrapS), wrapName(wrapT), (System.nanoTime() - readStart) / 1e6));
            return READ_OK;
        } catch (Throwable e) {
            stepAside = "cloud texture not readable: " + e;
            return READ_FAILED;
        } finally {
            GlStateManager._glBindBuffer(GL21C.GL_PIXEL_PACK_BUFFER, pack == readPbo ? 0 : pack);
            dropRead();
        }
    }

    /** A started texture read is thrown away (a reload came, or it landed). */
    private static void dropRead() {
        if (readFence != 0) {
            GL32C.glDeleteSync(readFence);
            readFence = 0;
        }
        if (readPbo != 0) {
            GL15C.glDeleteBuffers(readPbo);
            readPbo = 0;
        }
        reading = false;
    }

    private static boolean knownWrap(int m) {
        return m == GL11C.GL_REPEAT || m == GL12C.GL_CLAMP_TO_EDGE || m == GL14C.GL_MIRRORED_REPEAT;
    }

    private static String wrapName(int m) {
        return m == GL11C.GL_REPEAT ? "repeat" : m == GL12C.GL_CLAMP_TO_EDGE ? "clamp" : "mirrored";
    }

    private static int wrap(int i, int n, int mode) {
        if (mode == GL11C.GL_REPEAT) {
            return Math.floorMod(i, n);
        } else if (mode == GL12C.GL_CLAMP_TO_EDGE) {
            return Math.max(0, Math.min(n - 1, i));
        }
        int m = Math.floorMod(i, 2 * n);
        return m < n ? m : 2 * n - 1 - m;
    }

    /** No texel the UV rectangle (padded) can sample has any alpha: every fragment of the face is discarded. */
    private static boolean clear(float uMin, float uMax, float vMin, float vMax) {
        int c0 = (int) Math.floor(uMin * (double) tw - PAD);
        int c1 = (int) Math.floor(uMax * (double) tw + PAD);
        int r0 = (int) Math.floor(vMin * (double) th - PAD);
        int r1 = (int) Math.floor(vMax * (double) th + PAD);
        if (c1 - c0 >= tw && wrapS != GL12C.GL_CLAMP_TO_EDGE || r1 - r0 >= th && wrapT != GL12C.GL_CLAMP_TO_EDGE) {
            return false; // covers the whole texture in one direction: not worth the scan (vanilla's never does)
        }
        for (int r = r0; r <= r1; r++) {
            int row = wrap(r, th, wrapT) * tw;
            for (int c = c0; c <= c1; c++) {
                if (opaque[row + wrap(c, tw, wrapS)] != 0) {
                    return false;
                }
            }
        }
        return true;
    }

    /** A side of 8 cells from ({@code x}, {@code z}) on, along ({@code ax}, {@code az}): some solid cell has a clear one next to it on that side ({@code dx}, {@code dz}). */
    private static boolean seen(int x, int z, int ax, int az, int dx, int dz) {
        for (int i = 0; i < 8; i++) {
            int a = x + i * ax, b = z + i * az;
            if (opaque[(b & 255) * 256 + (a & 255)] != 0 && opaque[(b + dz & 255) * 256 + (a + dx & 255)] == 0) return true;
        }
        return false;
    }

    // ---------------------------------------------------------------- build record (shared by both paths)

    /** A build happened (vanilla's own or ours) from these arguments. */
    public static void built(double x, double y, double z, Vec3 color, boolean fancy, boolean ours) {
        if (rebuildingVanilla) {
            return; // our catch-up of vanilla's buffer, not a new build
        }
        gen++;
        recorded = true;
        rx = x;
        ry = y;
        rz = z;
        rcol = color;
        rfancy = fancy;
        builds++;
        if (!ours) {
            vanillaGen = gen;
        }
    }

    /** Vanilla's buffer holds an older build than the last one (ours ran since): rebuild it before vanilla draws. */
    public static boolean vanillaStale() {
        return recorded && vanillaGen != gen;
    }

    public static double rx() {
        return rx;
    }

    public static double ry() {
        return ry;
    }

    public static double rz() {
        return rz;
    }

    public static Vec3 rcol() {
        return rcol;
    }

    public static void vanillaRebuild(boolean start) {
        rebuildingVanilla = start;
        if (!start) {
            vanillaGen = gen;
            vanillaRebuilds++;
        }
    }

    /** So close to the layer (its thickness is 4) the near plane may cut a cloud open. */
    private static final double NEAR = 0.5;

    /**
     * Our mesh is current with the last build record (rebuilt from it if not). {@code bottom}: height of the clouds'
     * undersides above the camera now. False: nothing was built yet.
     */
    public static boolean ensure(double bottom) {
        if (!recorded) {
            return false;
        }
        boolean full = !boxes || !rfancy || bottom < NEAR && bottom > -4.0 - NEAR || !depthMask();
        if (bufGen == gen && buf != null && bufFull == full) {
            return true;
        }
        MeshData mesh = build(Tesselator.getInstance(), rx, ry, rz, rcol, rfancy, full);
        if (buf == null) {
            buf = new VertexBuffer(VertexBuffer.Usage.STATIC);
        }
        if (mesh != null) {
            buf.bind();
            buf.upload(mesh);
            VertexBuffer.unbind();
        }
        bufGen = gen;
        bufFull = full;
        ourBuilds++;
        return true;
    }

    /**
     * Vanilla's {@code buildClouds}, the same quads with the same float arithmetic in the same order, minus the faces
     * whose texture footprint is clear and, if not {@code full}, minus those that other faces hide. Null when none is left.
     */
    static MeshData build(Tesselator tesselator, double x, double y, double z, Vec3 cloudColor, boolean fancy, boolean full) {
        int cx = Mth.floor(x), cz = Mth.floor(z);
        float f3 = (float) Mth.floor(x) * 0.00390625F;
        float f4 = (float) Mth.floor(z) * 0.00390625F;
        float f5 = (float) cloudColor.x;
        float f6 = (float) cloudColor.y;
        float f7 = (float) cloudColor.z;
        float f8 = f5 * 0.9F;
        float f9 = f6 * 0.9F;
        float f10 = f7 * 0.9F;
        float f11 = f5 * 0.7F;
        float f12 = f6 * 0.7F;
        float f13 = f7 * 0.7F;
        float f14 = f5 * 0.8F;
        float f15 = f6 * 0.8F;
        float f16 = f7 * 0.8F;
        BufferBuilder bb = tesselator.getBuilder();
        bb.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL);
        float f17 = (float) Math.floor(y / 4.0) * 4.0F;
        int all = 0;
        int kept = 0;
        if (fancy) {
            for (int k = -3; k <= 4; k++) {
                for (int l = -3; l <= 4; l++) {
                    float f18 = (float) (k * 8);
                    float f19 = (float) (l * 8);
                    float u0 = (f18 + 0.0F) * 0.00390625F + f3;
                    float u1 = (f18 + 8.0F) * 0.00390625F + f3;
                    float v0 = (f19 + 0.0F) * 0.00390625F + f4;
                    float v1 = (f19 + 8.0F) * 0.00390625F + f4;
                    boolean cellClear = clear(u0, u1, v0, v1);
                    if (f17 > -5.0F && (full || f17 >= 0.0F)) {
                        all++;
                        if (!cellClear) {
                            kept++;
                            bb.addVertex(f18 + 0.0F, f17 + 0.0F, f19 + 8.0F)
                                    .setUv((f18 + 0.0F) * 0.00390625F + f3, (f19 + 8.0F) * 0.00390625F + f4)
                                    .setColor(f11, f12, f13, 0.8F)
                                    .setNormal(0.0F, -1.0F, 0.0F);
                            bb.addVertex(f18 + 8.0F, f17 + 0.0F, f19 + 8.0F)
                                    .setUv((f18 + 8.0F) * 0.00390625F + f3, (f19 + 8.0F) * 0.00390625F + f4)
                                    .setColor(f11, f12, f13, 0.8F)
                                    .setNormal(0.0F, -1.0F, 0.0F);
                            bb.addVertex(f18 + 8.0F, f17 + 0.0F, f19 + 0.0F)
                                    .setUv((f18 + 8.0F) * 0.00390625F + f3, (f19 + 0.0F) * 0.00390625F + f4)
                                    .setColor(f11, f12, f13, 0.8F)
                                    .setNormal(0.0F, -1.0F, 0.0F);
                            bb.addVertex(f18 + 0.0F, f17 + 0.0F, f19 + 0.0F)
                                    .setUv((f18 + 0.0F) * 0.00390625F + f3, (f19 + 0.0F) * 0.00390625F + f4)
                                    .setColor(f11, f12, f13, 0.8F)
                                    .setNormal(0.0F, -1.0F, 0.0F);
                        }
                    }

                    if (f17 <= 5.0F && (full || f17 < 0.0F)) {
                        all++;
                        if (!cellClear) {
                            kept++;
                            bb.addVertex(f18 + 0.0F, f17 + 4.0F - 9.765625E-4F, f19 + 8.0F)
                                    .setUv((f18 + 0.0F) * 0.00390625F + f3, (f19 + 8.0F) * 0.00390625F + f4)
                                    .setColor(f5, f6, f7, 0.8F)
                                    .setNormal(0.0F, 1.0F, 0.0F);
                            bb.addVertex(f18 + 8.0F, f17 + 4.0F - 9.765625E-4F, f19 + 8.0F)
                                    .setUv((f18 + 8.0F) * 0.00390625F + f3, (f19 + 8.0F) * 0.00390625F + f4)
                                    .setColor(f5, f6, f7, 0.8F)
                                    .setNormal(0.0F, 1.0F, 0.0F);
                            bb.addVertex(f18 + 8.0F, f17 + 4.0F - 9.765625E-4F, f19 + 0.0F)
                                    .setUv((f18 + 8.0F) * 0.00390625F + f3, (f19 + 0.0F) * 0.00390625F + f4)
                                    .setColor(f5, f6, f7, 0.8F)
                                    .setNormal(0.0F, 1.0F, 0.0F);
                            bb.addVertex(f18 + 0.0F, f17 + 4.0F - 9.765625E-4F, f19 + 0.0F)
                                    .setUv((f18 + 0.0F) * 0.00390625F + f3, (f19 + 0.0F) * 0.00390625F + f4)
                                    .setColor(f5, f6, f7, 0.8F)
                                    .setNormal(0.0F, 1.0F, 0.0F);
                        }
                    }

                    if (k > -1) {
                        for (int i1 = 0; i1 < 8; i1++) {
                            all++;
                            float u = (f18 + (float) i1 + 0.5F) * 0.00390625F + f3;
                            if (clear(u, u, v0, v1) || !full && (!seen(cx + k * 8 + i1, cz + l * 8, 0, 1, -1, 0))) {
                                continue;
                            }
                            kept++;
                            bb.addVertex(f18 + (float) i1 + 0.0F, f17 + 0.0F, f19 + 8.0F)
                                    .setUv((f18 + (float) i1 + 0.5F) * 0.00390625F + f3, (f19 + 8.0F) * 0.00390625F + f4)
                                    .setColor(f8, f9, f10, 0.8F)
                                    .setNormal(-1.0F, 0.0F, 0.0F);
                            bb.addVertex(f18 + (float) i1 + 0.0F, f17 + 4.0F, f19 + 8.0F)
                                    .setUv((f18 + (float) i1 + 0.5F) * 0.00390625F + f3, (f19 + 8.0F) * 0.00390625F + f4)
                                    .setColor(f8, f9, f10, 0.8F)
                                    .setNormal(-1.0F, 0.0F, 0.0F);
                            bb.addVertex(f18 + (float) i1 + 0.0F, f17 + 4.0F, f19 + 0.0F)
                                    .setUv((f18 + (float) i1 + 0.5F) * 0.00390625F + f3, (f19 + 0.0F) * 0.00390625F + f4)
                                    .setColor(f8, f9, f10, 0.8F)
                                    .setNormal(-1.0F, 0.0F, 0.0F);
                            bb.addVertex(f18 + (float) i1 + 0.0F, f17 + 0.0F, f19 + 0.0F)
                                    .setUv((f18 + (float) i1 + 0.5F) * 0.00390625F + f3, (f19 + 0.0F) * 0.00390625F + f4)
                                    .setColor(f8, f9, f10, 0.8F)
                                    .setNormal(-1.0F, 0.0F, 0.0F);
                        }
                    }

                    if (k <= 1) {
                        for (int j2 = 0; j2 < 8; j2++) {
                            all++;
                            float u = (f18 + (float) j2 + 0.5F) * 0.00390625F + f3;
                            if (clear(u, u, v0, v1) || !full && (k * 8 + j2 > 0 || !seen(cx + k * 8 + j2, cz + l * 8, 0, 1, 1, 0))) {
                                continue;
                            }
                            kept++;
                            bb.addVertex(f18 + (float) j2 + 1.0F - 9.765625E-4F, f17 + 0.0F, f19 + 8.0F)
                                    .setUv((f18 + (float) j2 + 0.5F) * 0.00390625F + f3, (f19 + 8.0F) * 0.00390625F + f4)
                                    .setColor(f8, f9, f10, 0.8F)
                                    .setNormal(1.0F, 0.0F, 0.0F);
                            bb.addVertex(f18 + (float) j2 + 1.0F - 9.765625E-4F, f17 + 4.0F, f19 + 8.0F)
                                    .setUv((f18 + (float) j2 + 0.5F) * 0.00390625F + f3, (f19 + 8.0F) * 0.00390625F + f4)
                                    .setColor(f8, f9, f10, 0.8F)
                                    .setNormal(1.0F, 0.0F, 0.0F);
                            bb.addVertex(f18 + (float) j2 + 1.0F - 9.765625E-4F, f17 + 4.0F, f19 + 0.0F)
                                    .setUv((f18 + (float) j2 + 0.5F) * 0.00390625F + f3, (f19 + 0.0F) * 0.00390625F + f4)
                                    .setColor(f8, f9, f10, 0.8F)
                                    .setNormal(1.0F, 0.0F, 0.0F);
                            bb.addVertex(f18 + (float) j2 + 1.0F - 9.765625E-4F, f17 + 0.0F, f19 + 0.0F)
                                    .setUv((f18 + (float) j2 + 0.5F) * 0.00390625F + f3, (f19 + 0.0F) * 0.00390625F + f4)
                                    .setColor(f8, f9, f10, 0.8F)
                                    .setNormal(1.0F, 0.0F, 0.0F);
                        }
                    }

                    if (l > -1) {
                        for (int k2 = 0; k2 < 8; k2++) {
                            all++;
                            float v = (f19 + (float) k2 + 0.5F) * 0.00390625F + f4;
                            if (clear(u0, u1, v, v) || !full && (!seen(cx + k * 8, cz + l * 8 + k2, 1, 0, 0, -1))) {
                                continue;
                            }
                            kept++;
                            bb.addVertex(f18 + 0.0F, f17 + 4.0F, f19 + (float) k2 + 0.0F)
                                    .setUv((f18 + 0.0F) * 0.00390625F + f3, (f19 + (float) k2 + 0.5F) * 0.00390625F + f4)
                                    .setColor(f14, f15, f16, 0.8F)
                                    .setNormal(0.0F, 0.0F, -1.0F);
                            bb.addVertex(f18 + 8.0F, f17 + 4.0F, f19 + (float) k2 + 0.0F)
                                    .setUv((f18 + 8.0F) * 0.00390625F + f3, (f19 + (float) k2 + 0.5F) * 0.00390625F + f4)
                                    .setColor(f14, f15, f16, 0.8F)
                                    .setNormal(0.0F, 0.0F, -1.0F);
                            bb.addVertex(f18 + 8.0F, f17 + 0.0F, f19 + (float) k2 + 0.0F)
                                    .setUv((f18 + 8.0F) * 0.00390625F + f3, (f19 + (float) k2 + 0.5F) * 0.00390625F + f4)
                                    .setColor(f14, f15, f16, 0.8F)
                                    .setNormal(0.0F, 0.0F, -1.0F);
                            bb.addVertex(f18 + 0.0F, f17 + 0.0F, f19 + (float) k2 + 0.0F)
                                    .setUv((f18 + 0.0F) * 0.00390625F + f3, (f19 + (float) k2 + 0.5F) * 0.00390625F + f4)
                                    .setColor(f14, f15, f16, 0.8F)
                                    .setNormal(0.0F, 0.0F, -1.0F);
                        }
                    }

                    if (l <= 1) {
                        for (int l2 = 0; l2 < 8; l2++) {
                            all++;
                            float v = (f19 + (float) l2 + 0.5F) * 0.00390625F + f4;
                            if (clear(u0, u1, v, v) || !full && (l * 8 + l2 > 0 || !seen(cx + k * 8, cz + l * 8 + l2, 1, 0, 0, 1))) {
                                continue;
                            }
                            kept++;
                            bb.addVertex(f18 + 0.0F, f17 + 4.0F, f19 + (float) l2 + 1.0F - 9.765625E-4F)
                                    .setUv((f18 + 0.0F) * 0.00390625F + f3, (f19 + (float) l2 + 0.5F) * 0.00390625F + f4)
                                    .setColor(f14, f15, f16, 0.8F)
                                    .setNormal(0.0F, 0.0F, 1.0F);
                            bb.addVertex(f18 + 8.0F, f17 + 4.0F, f19 + (float) l2 + 1.0F - 9.765625E-4F)
                                    .setUv((f18 + 8.0F) * 0.00390625F + f3, (f19 + (float) l2 + 0.5F) * 0.00390625F + f4)
                                    .setColor(f14, f15, f16, 0.8F)
                                    .setNormal(0.0F, 0.0F, 1.0F);
                            bb.addVertex(f18 + 8.0F, f17 + 0.0F, f19 + (float) l2 + 1.0F - 9.765625E-4F)
                                    .setUv((f18 + 8.0F) * 0.00390625F + f3, (f19 + (float) l2 + 0.5F) * 0.00390625F + f4)
                                    .setColor(f14, f15, f16, 0.8F)
                                    .setNormal(0.0F, 0.0F, 1.0F);
                            bb.addVertex(f18 + 0.0F, f17 + 0.0F, f19 + (float) l2 + 1.0F - 9.765625E-4F)
                                    .setUv((f18 + 0.0F) * 0.00390625F + f3, (f19 + (float) l2 + 0.5F) * 0.00390625F + f4)
                                    .setColor(f14, f15, f16, 0.8F)
                                    .setNormal(0.0F, 0.0F, 1.0F);
                        }
                    }
                }
            }
        } else {
            for (int l1 = -32; l1 < 32; l1 += 32) {
                for (int i2 = -32; i2 < 32; i2 += 32) {
                    all++;
                    if (clear((float) (l1 + 0) * 0.00390625F + f3, (float) (l1 + 32) * 0.00390625F + f3,
                            (float) (i2 + 0) * 0.00390625F + f4, (float) (i2 + 32) * 0.00390625F + f4)) {
                        continue;
                    }
                    kept++;
                    bb.addVertex((float) (l1 + 0), f17, (float) (i2 + 32))
                            .setUv((float) (l1 + 0) * 0.00390625F + f3, (float) (i2 + 32) * 0.00390625F + f4)
                            .setColor(f5, f6, f7, 0.8F)
                            .setNormal(0.0F, -1.0F, 0.0F);
                    bb.addVertex((float) (l1 + 32), f17, (float) (i2 + 32))
                            .setUv((float) (l1 + 32) * 0.00390625F + f3, (float) (i2 + 32) * 0.00390625F + f4)
                            .setColor(f5, f6, f7, 0.8F)
                            .setNormal(0.0F, -1.0F, 0.0F);
                    bb.addVertex((float) (l1 + 32), f17, (float) (i2 + 0))
                            .setUv((float) (l1 + 32) * 0.00390625F + f3, (float) (i2 + 0) * 0.00390625F + f4)
                            .setColor(f5, f6, f7, 0.8F)
                            .setNormal(0.0F, -1.0F, 0.0F);
                    bb.addVertex((float) (l1 + 0), f17, (float) (i2 + 0))
                            .setUv((float) (l1 + 0) * 0.00390625F + f3, (float) (i2 + 0) * 0.00390625F + f4)
                            .setColor(f5, f6, f7, 0.8F)
                            .setNormal(0.0F, -1.0F, 0.0F);
                }
            }
        }
        lastAll = all;
        lastKept = kept;
        bufQuads = kept;
        return bb.build();
    }

    // ---------------------------------------------------------------- draw

    /**
     * The passes of vanilla's loop with our buffer, the model view already on the pose. State before, while drawing and
     * after is vanilla's, but for the colour pass's depth test and depth writes (see the class comment).
     */
    public static void draw(Matrix4f pose, Matrix4f projection, boolean fancy) {
        frames++;
        TagBatch.barrier("clouds");
        if (buf == null) {
            buf = new VertexBuffer(VertexBuffer.Usage.STATIC);
        }
        buf.bind();
        RenderType type = ee.vance.antimatter.plain.OldGame.clouds(fancy);
        type.setupRenderState();
        ShaderInstance shader = RenderSystem.getShader();
        if (shader != null) {
            shader.setDefaultUniforms(VertexFormat.Mode.QUADS, pose, projection, Minecraft.getInstance().getWindow());
            shader.apply();
        }
        if (bufQuads > 0 && shader != null) {
            buf.draw();
        }
        if (fancy) {
            // what clearing the depth-only type and setting up the colour type leaves: colour writes back on
            RenderSystem.colorMask(true, true, true, true);
            boolean equal = depthMask();
            if (equal) {
                RenderSystem.depthMask(false);
                RenderSystem.depthFunc(GL11C.GL_EQUAL);
                equalPasses++;
            }
            if (bufQuads > 0 && shader != null) {
                buf.draw();
            }
            if (equal) {
                RenderSystem.depthFunc(GL11C.GL_LEQUAL);
                RenderSystem.depthMask(true);
            }
        }
        if (shader != null) {
            shader.clear();
        }
        ee.vance.antimatter.plain.OldGame.clouds(false).clearRenderState();
        VertexBuffer.unbind();
    }

    /** Depth writes on right now (GlStateManager's tracked mask; the driver if that cannot be read). */
    private static boolean depthMask() {
        if (!depthLooked) {
            depthLooked = true;
            try {
                java.lang.reflect.Field df = GlStateManager.class.getDeclaredField("DEPTH");
                df.setAccessible(true);
                depthState = df.get(null);
                depthMaskField = depthState.getClass().getDeclaredField("mask");
                depthMaskField.setAccessible(true);
                depthMaskField.getBoolean(depthState);
            } catch (Throwable t) {
                depthMaskField = null;
            }
        }
        if (depthMaskField != null) {
            try {
                return depthMaskField.getBoolean(depthState);
            } catch (Throwable t) {
                depthMaskField = null;
            }
        }
        return GL11C.glGetBoolean(GL11C.GL_DEPTH_WRITEMASK);
    }

    public static String stats() {
        return String.format(Locale.ROOT, "clouds %s: %d frames drawn, %d by vanilla; %d builds (%d meshes of ours, %d vanilla catch-ups), last mesh %d of %d faces; %d equal-depth colour passes; %d texture reads%s",
                Feature.CLOUDS.on() ? "on" : "off", frames, vanillaFrames, builds, ourBuilds, vanillaRebuilds, lastKept, lastAll, equalPasses, texReads,
                stepAside.isEmpty() ? "" : "; vanilla because " + stepAside);
    }
}
