package ee.vance.antimatter.rendercore;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.gpu.Gpu;
import ee.vance.antimatter.gpu.GpuBuffer;
import ee.vance.antimatter.gpu.GpuDevice;
import ee.vance.antimatter.gpu.GpuFence;
import ee.vance.antimatter.gpu.GuestState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;

/**
 * Render core: the submission path of every immediate draw.
 *
 * <p>Vanilla draws everything that is not terrain, sky or clouds in immediate mode (entities, block entities,
 * particles, the HUD, screens, text, the hand, weather): each draw fills a fresh vertex buffer with
 * {@code glBufferData} (and its index buffer when sorted), then runs the shader protocol (12 sampler names built as new
 * strings, a uniform location looked up by name for each sampler, every uniform uploaded again, the program and every
 * sampler unbound after the draw). Here the same draw keeps the same vertices, the same indices, the same shader, the
 * same uniform values and the same GL state, issued at the same moment, but:
 * <ul>
 *   <li>vertices and sorted indices go into one GPU arena that lives for the session (a ring of per-frame segments,
 *       each reused only after a fence says the GPU is done with it), written with one copy into a persistent mapping
 *       where the driver has one, else one {@code glBufferSubData}: no buffer reallocation per draw;</li>
 *   <li>one vertex array per vertex format, set up with vanilla's own attribute setup (formats other mods add keep
 *       their setup). Sequential-index draws whose shader never reads {@code gl_VertexID} start at their vertex's
 *       place in vanilla's shared sequential index buffer, so the attributes stay pointed at the arena's start; the
 *       others get their attributes pointed at their own bytes ({@code gl_VertexID} counts from 0 as in vanilla);</li>
 *   <li>the shader protocol and texture setup cost only what changed ({@link FastShader}).</li>
 * </ul>
 * The draw itself goes through {@code GlStateManager._drawElements}, so every feature that watches draws still sees it.
 * Anything else takes vanilla's path for that one draw: a shader class other than vanilla's {@link ShaderInstance}
 * (Iris's and other mods' own shader classes; a shader pack host's instances marked
 * {@link ee.vance.antimatter.api.ShaderBridge.HostShader} are drawn here, their {@code apply} is their before-draw
 * hook), a draw off the render thread, a frame that filled its segment.
 * Render thread only.
 */
public final class Submit {
    private static final int SEGMENTS = 4;
    private static final boolean SYNC_TRIM = ee.vance.antimatter.core.Feature.SYNC_TRIM.on();
    private static final long MIN_SEGMENT = 2L << 20;
    private static final long MAX_SEGMENT = 32L << 20;
    private static int arenaGen;
    /**
     * Furthest index the fixed-attribute draws may ask vanilla's shared sequential index buffer to reach (1.5 M; it grows
     * to twice what is asked, so at most about 12 MB of 32-bit indices).
     */
    private static final long MAX_SEQ_INDICES = 3L << 16;

    /** One buffer per segment; a frame writes into its segment's buffer only. */
    private static final GpuBuffer[] SEG = new GpuBuffer[SEGMENTS];
    private static final long[] SEG_ADDR = new long[SEGMENTS];
    private static final long[] SEG_CAP = new long[SEGMENTS];
    /** Buffers a frame outgrew while drawing from them: closed once that segment's fence has signaled. */
    @SuppressWarnings("unchecked")
    private static final java.util.ArrayList<GpuBuffer>[] RETIRED = new java.util.ArrayList[SEGMENTS];
    /** The segment buffer this frame writes into, and its persistent mapping (0 when written with sub-data). */
    private static GpuBuffer arena;
    private static long mappedAddress;
    /** Capacity every segment grows to at its next use (the largest any frame needed so far). */
    private static long segSize = MIN_SEGMENT;
    private static int seg = -1;
    private static long head;
    private static boolean append;
    private static int framesInSegment;
    private static long continuedFrames;
    private static final GpuFence[] FENCES = new GpuFence[SEGMENTS];
    /** Frame-sync token protecting each segment instead of its fence (0: the fence, if armed, protects it). */
    private static final long[] SEG_TOKEN = new long[SEGMENTS];
    static long tokenEnds;
    static long tokenWaits;
    private static SegmentPairs pairs;
    private static boolean frameOpen;
    private static boolean inDraw;
    private static boolean broken;
    private static GuestState guest;

    /** One vertex array per vertex format, its attribute arrays enabled once. */
    static final class Fmt {
        final int vao;
        final VertexFormatElement[] elements;
        final long[] offsets;
        final int stride;
        /** Arena generation the attributes point at the start of, or -1 when they point at one draw's bytes. */
        int pointedAt = -1;

        Fmt(VertexFormat format) {
            List<VertexFormatElement> list = format.getElements();
            elements = list.toArray(new VertexFormatElement[0]);
            offsets = new long[elements.length];
            for (int j = 0; j < elements.length; j++) {
                offsets[j] = format.getOffset(elements[j]);
            }
            stride = format.getVertexSize();
            vao = GlStateManager._glGenVertexArrays();
            GlStateManager._glBindVertexArray(vao);
            for (int j = 0; j < elements.length; j++) {
                GlStateManager._enableVertexAttribArray(j);
            }
        }
    }

    private static final IdentityHashMap<VertexFormat, Fmt> FORMATS = new IdentityHashMap<>();

    // stats (plain counters, read by /antimatter render core)
    static long draws;
    static long baseDraws;
    static long vanillaDraws;
    static long bytes;
    static long overflows;
    static long fenceWaits;
    /** Frames whose immediate draws took vanilla's path because the GPU had not finished the segment's last frame in 250 ms. */
    static long gpuLate;
    static long segmentAllocs;
    private static long frameBytes;
    private static long peakFrameBytes;

    private Submit() {
    }

    /**
     * BufferUploader._drawWithShader: draws the mesh through the core and returns true, or returns false for vanilla's
     * path. Same draw, same moment.
     */
    public static boolean draw(MeshData mesh) {
        if (!checked) {
            check();
        }
        if (inDraw || broken || !RenderSystem.isOnRenderThread()) {
            vanillaDraws++;
            return false;
        }
        ShaderInstance shader = RenderSystem.getShader();
        if (shader == null || shader.getClass() != ShaderInstance.class && !(shader instanceof ee.vance.antimatter.api.ShaderBridge.HostShader)
                || !FastShader.eligible(shader)) {
            vanillaDraws++;
            return false;
        }
        inDraw = true;
        try {
            MeshData.DrawState ds = mesh.drawState();
            ByteBuffer vb = mesh.vertexBuffer();
            ByteBuffer ib = mesh.indexBuffer();
            int vBytes = vb.remaining();
            int iBytes = ib == null ? 0 : ib.remaining();
            if (!begin()) {
                vanillaDraws++;
                return false;
            }
            Fmt f = fmt(ds.format());
            // sequential indices and a shader that never reads gl_VertexID: the vertices start at a vertex index V of
            // the arena (a multiple of 4) and the draw starts at V's place in vanilla's sequential index buffer, so the
            // attribute pointers stay where they are; otherwise they are pointed at this draw's bytes (exact gl_VertexID)
            int vStride = ib == null && f.stride % 4 == 0 ? seqVertexStride(ds.mode()) : 0;
            boolean useBase = vStride > 0 && ((CoreShader) shader).antimatter$vertexIdFree();
            long vOff = useBase ? alignTo(head, 4L * f.stride) : align(head, 16);
            long iOff = align(vOff + vBytes, 4);
            long end = iOff + iBytes;
            if (end > SEG_CAP[seg]) {
                // this frame outgrew its segment: a bigger buffer now, without waiting for anything (the draws already
                // made from the old one keep it alive until the GPU is done; it is closed when this segment comes back)
                long cap = Math.min(MAX_SEGMENT, Math.max(4 * SEG_CAP[seg], Long.highestOneBit(Math.max(1, 2 * (vBytes + iBytes + 64))) << 1));
                if (vBytes + iBytes + 64L * f.stride > cap) {
                    vanillaDraws++;
                    return false;
                }
                // Running out of tail space after several small frames
                // does not mean subsequent frames need a larger arena.
                if (framesInSegment > 0 && end - head <= SEG_CAP[seg] && frameBytes + end - head <= SEG_CAP[seg])
                    cap = SEG_CAP[seg];
                replaceSegment(seg, cap, true);
                segSize = Math.max(segSize, cap);
                overflows++;
                head = 0;
                vOff = 0;
                iOff = align(vOff + vBytes, 4);
                end = iOff + iBytes;
            }
            write(vOff, vb, vBytes);
            if (ib != null) {
                write(iOff, ib, iBytes);
            }
            head = end;
            frameBytes += vBytes + iBytes;
            long firstIndex = useBase ? vOff / f.stride / vStride * seqIndexStride(ds.mode()) : -1;
            if (firstIndex + ds.indexCount() > MAX_SEQ_INDICES) {
                // far into the segment: vanilla's shared index buffer would have to grow (each growth regenerates every
                // index in Java), so these point their attributes instead
                useBase = false;
                firstIndex = -1;
            }

            // vanilla's VertexBuffer.drawWithShader: the same uniforms from the same matrices
            shader.setDefaultUniforms(ds.mode(), RenderSystem.getModelViewMatrix(), RenderSystem.getProjectionMatrix(),
                    Minecraft.getInstance().getWindow());
            int indexType;
            long indexOffset;
            if (useBase) {
                pointAtArena(f);
                RenderSystem.AutoStorageIndexBuffer seq = RenderSystem.getSequentialBuffer(ds.mode());
                seq.bind((int) (firstIndex + ds.indexCount()));
                indexType = seq.type().asGLType;
                indexOffset = firstIndex * seq.type().bytes;
                baseDraws++;
            } else if (ib == null) {
                bindVertices(f, vOff);
                RenderSystem.AutoStorageIndexBuffer seq = RenderSystem.getSequentialBuffer(ds.mode());
                seq.bind(ds.indexCount());
                indexType = seq.type().asGLType;
                indexOffset = 0;
            } else {
                bindVertices(f, vOff);
                guest.bindElementBuffer(arena);
                indexType = ds.indexType().asGLType;
                indexOffset = iOff;
            }
            // then vanilla's apply, draw and clear at the same moment
            shader.apply();
            GlStateManager._drawElements(ds.mode().asGLMode, ds.indexCount(), indexType, indexOffset);
            shader.clear();
            mesh.close();
            draws++;
            bytes += vBytes + iBytes;
            return true;
        } catch (Throwable t) {
            broken = true;
            Guard.fail(Feature.RENDER_CORE, t);
            // the mesh may be drawn by vanilla's path now: nothing of it was drawn here
            return false;
        } finally {
            inDraw = false;
        }
    }

    /** Inside the core's own draw (its apply, draw and clear). */
    public static boolean drawing() {
        return inDraw;
    }

    static Fmt fmt(VertexFormat format) {
        Fmt f = FORMATS.get(format);
        if (f == null) {
            f = new Fmt(format);
            FORMATS.put(format, f);
        }
        return f;
    }

    /** Binds the format's vertex array and points its attributes at the arena bytes starting at {@code offset}. */
    static void bindVertices(Fmt f, long offset) {
        GlStateManager._glBindVertexArray(f.vao);
        BufferUploader.invalidate();
        guest.bindArrayBuffer(arena);
        for (int j = 0; j < f.elements.length; j++) {
            f.elements[j].setupBufferState(j, offset + f.offsets[j], f.stride);
        }
        f.pointedAt = -1;
    }

    /** Binds the format's vertex array with its attributes at the start of the arena (set again only when they moved). */
    static void pointAtArena(Fmt f) {
        GlStateManager._glBindVertexArray(f.vao);
        BufferUploader.invalidate();
        if (f.pointedAt != arenaGen) {
            guest.bindArrayBuffer(arena);
            for (int j = 0; j < f.elements.length; j++) {
                f.elements[j].setupBufferState(j, f.offsets[j], f.stride);
            }
            f.pointedAt = arenaGen;
        }
    }

    /** Vertices per index group of vanilla's sequential index buffer for a mode (quads and lines: 4 to 6, else 1 to 1). */
    static int seqVertexStride(VertexFormat.Mode mode) {
        return mode == VertexFormat.Mode.QUADS || mode == VertexFormat.Mode.LINES ? 4 : 1;
    }

    static int seqIndexStride(VertexFormat.Mode mode) {
        return mode == VertexFormat.Mode.QUADS || mode == VertexFormat.Mode.LINES ? 6 : 1;
    }

    private static long alignTo(long v, long a) {
        return (v + a - 1) / a * a;
    }

    private static boolean checked;

    /** Another mod that patches vanilla's immediate draw or upload keeps vanilla's path for every draw. */
    private static void check() {
        checked = true;
        String a = FastShader.foreign("com/mojang/blaze3d/vertex/BufferUploader", "_drawWithShader");
        String b = FastShader.foreign("com/mojang/blaze3d/vertex/VertexBuffer", "upload");
        if (a != null || b != null) {
            broken = true;
            Log.info("Render core: immediate draws keep vanilla's path, another mod patches it: " + (a != null ? a : "") + " " + (b != null ? b : ""));
        }
    }

    private static long align(long v, int a) {
        return (v + a - 1) & -(long) a;
    }

    private static void write(long offset, ByteBuffer src, int n) {
        if (mappedAddress != 0) {
            MemoryUtil.memCopy(MemoryUtil.memAddress(src), mappedAddress + offset, n);
        } else {
            Gpu.device().encoder().writeBuffer(arena, offset, src);
        }
    }

    /** First draw of a frame: the next segment, once the GPU finished the frame that used it last. */
    private static boolean begin() {
        if (frameOpen) {
            return true;
        }
        if (append) {
            // This frame starts after the previous frame's last byte.
            // Do not rotate, reset the mapping or release old storage.
            append = false;
            frameBytes = 0;
            frameOpen = true;
            continuedFrames++;
            return true;
        }
        GpuDevice dev = Gpu.device();
        if (guest == null) {
            guest = dev.guest();
            if (guest == null) {
                broken = true;
                return false;
            }
            if (SYNC_TRIM) {
                pairs = new SegmentPairs(SEGMENTS, dev::createFence, dev.encoder()::signal);
            }
            for (int i = 0; i < SEGMENTS; i++) {
                if (!SYNC_TRIM) {
                    FENCES[i] = dev.createFence();
                }
                RETIRED[i] = new java.util.ArrayList<>();
            }
        }
        int next = (seg + 1) % SEGMENTS;
        if (!SYNC_TRIM && SEG_TOKEN[next] != 0) {
            if (!awaitToken(SEG_TOKEN[next])) {
                return false;
            }
            SEG_TOKEN[next] = 0;
        } else if (!(SYNC_TRIM ? pairs.acquire(next) : awaitSegment(FENCES[next]))) {
            return false;
        }
        seg = next;
        framesInSegment = 0;
        for (GpuBuffer old : RETIRED[seg]) {
            old.close();
        }
        RETIRED[seg].clear();
        if (SEG[seg] == null || SEG_CAP[seg] < segSize) {
            replaceSegment(seg, segSize, false);
        }
        arena = SEG[seg];
        mappedAddress = SEG_ADDR[seg];
        arenaGen++;
        head = 0;
        frameBytes = 0;
        frameOpen = true;
        return true;
    }

    /** A segment protected by a frame-sync token: free once that frame finished (no GL call), else the bounded wait. */
    private static boolean awaitToken(long token) {
        if (ee.vance.antimatter.frame.FrameSync.done(token)) {
            return true;
        }
        tokenWaits++;
        fenceWaits++;
        if (!ee.vance.antimatter.frame.FrameSync.await(token, 250_000_000L)) {
            if (gpuLate++ == 0) {
                Log.warn("Render core: the GPU did not finish a frame within 250 ms; immediate draws take vanilla's path until it has (logged once, see /antimatter core)");
            }
            return false;
        }
        return true;
    }

    private static boolean awaitSegment(GpuFence fence) {
        if (fence.armed() && !fence.poll()) {
            fenceWaits++;
            boolean done = fence.await(250_000_000L);
            if (!done) {
                // bounded: this frame's immediate draws take vanilla's path; the next frame asks again (logged once,
                // counted in the stats: a GPU that stalls for seconds must not also flood the log every frame)
                if (gpuLate++ == 0) {
                    Log.warn("Render core: the GPU did not finish a frame within 250 ms; immediate draws take vanilla's path until it has (logged once, see /antimatter core)");
                }
                return false;
            }
        }
        fence.reset();
        return true;
    }

    /**
     * A new buffer of {@code cap} bytes for segment {@code s}. {@code inUse}: the current frame drew from the old one, so it
     * is kept until the segment's fence has signaled; otherwise that fence has signaled already and it goes now.
     */
    private static void replaceSegment(int s, long cap, boolean inUse) {
        GpuDevice dev = Gpu.device();
        GpuBuffer old = SEG[s];
        if (old != null) {
            if (inUse) {
                RETIRED[s].add(old);
            } else {
                old.close();
            }
        }
        boolean persistent = dev.caps().persistentMapping;
        int usage = GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_INDEX | GpuBuffer.USAGE_COPY_DST
                | (persistent ? GpuBuffer.USAGE_MAP_WRITE | GpuBuffer.USAGE_PERSISTENT : 0);
        GpuBuffer b = dev.createBuffer("antimatter render core segment " + s, usage, cap);
        ByteBuffer m = b.mapped();
        SEG[s] = b;
        SEG_ADDR[s] = m != null ? MemoryUtil.memAddress(m) : 0;
        SEG_CAP[s] = cap;
        if (s == seg) {
            arena = b;
            mappedAddress = SEG_ADDR[s];
            arenaGen++;
        }
        segmentAllocs++;
    }

    /** RenderSystem.flipFrame: fence one completed segment or a completed pair, including any retired buffers. */
    public static void endFrame() {
        if (!frameOpen) {
            if (pairs != null) {
                pairs.endFrame(-1);
            }
            return;
        }
        frameOpen = false;
        peakFrameBytes = Math.max(peakFrameBytes, frameBytes);
        if (!SYNC_TRIM && mappedAddress != 0 && !broken && RETIRED[seg].isEmpty()
                && ++framesInSegment < 8 && head <= 128 * 1024L) {
            append = true;
            return;
        }
        try {
            if (SYNC_TRIM) {
                pairs.endFrame(seg);
            } else if (ee.vance.antimatter.frame.FrameSync.usable()) {
                // the fence armed after this frame's swap covers the segment (no fence in the middle of the swap)
                FENCES[seg].reset();
                SEG_TOKEN[seg] = ee.vance.antimatter.frame.FrameSync.token();
                tokenEnds++;
            } else {
                SEG_TOKEN[seg] = 0;
                Gpu.device().encoder().signal(FENCES[seg]);
            }
        } catch (Throwable t) {
            broken = true;
            Guard.fail(Feature.RENDER_CORE, t);
        }
    }

    public static String stats() {
        String sync = pairs == null ? continuedFrames + " appends, " + tokenEnds + " frame-sync segments (" + tokenWaits + " waited), " + fenceWaits + " fence waits (" + gpuLate + " frames vanilla because the GPU was over 250 ms late)"
                : "paired fences, " + pairs.busyFrames + " busy frames used vanilla uploads";
        return String.format(Locale.ROOT,
                "Render core submission: %d draws through the arena (%d with fixed attributes), %d by vanilla's path; %.1f MB uploaded, peak %d KB per frame, segments %d MB, %d grown mid-frame, %d buffers made, %s, %s",
                draws, baseDraws, vanillaDraws, bytes / 1048576.0, peakFrameBytes >> 10, segSize >> 20, overflows, segmentAllocs, sync,
                mappedAddress != 0 ? "persistent mapping" : arena != null ? "buffer writes" : "no arena yet");
    }
}
