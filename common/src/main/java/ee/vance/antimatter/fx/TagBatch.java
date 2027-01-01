package ee.vance.antimatter.fx;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexFormat;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;

/**
 * Name tags drawn together ({@code text.tagBatch}, T1). Every name tag draws its see-through pass and its normal pass
 * as two text batches into the shared buffer of the entity buffer source, and each switch between them is a draw call
 * (about 600 draws for 300 holograms). For consecutive tags whose screen rectangles do not overlap, vanilla's draws
 * {@code S1 N1 S2 N2 ... Sk Nk} touch disjoint pixels per tag, so they commute across tags: the result is the same as
 * {@code S1..Sk} then {@code N1..Nk}. Each merged batch is sorted with vanilla's stable sort, which keeps every tag's
 * own quad order. So the batches vanilla would draw are taken out of the buffer source at the moment it would draw
 * them, collected per position in the tag's batch sequence, and drawn as one batch each when anything else happens:
 * another buffer request, the end of the pass, any other draw, a target, viewport or clear change, a tag that overlaps
 * one already collected, a change of matrices, fog, shader colour or GL state. The batch that vanilla still holds
 * pending at that moment stays in vanilla's hands.
 *
 * <p>Proof per tag: its rectangle (the text, its background and a margin) projected with the current projection and
 * model view; a tag that reaches behind the camera is never merged. Only vanilla's own buffer source, only tags drawn
 * by vanilla's {@code renderNameTag} body, only when every batch of a tag follows the first tag's sequence of render
 * types. Draws by {@code render.batch} are barriers like any other draw.
 */
public final class TagBatch {
    public static long tagsMerged;
    public static long tagsVanilla;
    public static long drawsSaved;
    public static long runs;
    public static long overlaps;
    private static final int MAX_TAGS = 256;
    private static final float MARGIN_PX = 2.0F;

    /** The run's buffer source, or null when no run is open. */
    private static MultiBufferSource.BufferSource source;
    private static final List<RenderType> PATTERN = new ArrayList<>();
    private static final List<Batch> BATCHES = new ArrayList<>();
    private static final IdentityHashMap<BufferBuilder, Integer> BUILDERS = new IdentityHashMap<>();
    private static final float[] RECTS = new float[MAX_TAGS * 4];
    private static int tags;
    private static boolean inTag;
    private static int batchIndex;
    private static boolean drawing;
    private static boolean taken;
    private static final Matrix4f TMP = new Matrix4f();
    private static final Vector4f V = new Vector4f();
    private static ByteBufferBuilder sortBuffer;

    /** Vertex memory reused across runs (a run is often a handful of tags, many runs per frame). */
    private static final java.util.ArrayDeque<ByteBufferBuilder> POOL = new java.util.ArrayDeque<>();

    private static final class Batch {
        final RenderType type;
        final ByteBufferBuilder bytes;
        int vertices;
        int parts;

        Batch(RenderType type) {
            this.type = type;
            ByteBufferBuilder b = POOL.poll();
            this.bytes = b != null ? b : new ByteBufferBuilder(4096);
        }

        void release(boolean clean) {
            if (clean && POOL.size() < 4) {
                ByteBufferBuilder.Result left = bytes.build(); // anything not drawn is dropped, the memory starts empty
                if (left != null) {
                    left.close();
                }
                POOL.push(bytes);
            } else {
                bytes.close();
            }
        }
    }

    private TagBatch() {
    }

    private static int ready;

    public static boolean usable(MultiBufferSource buffer) {
        // render.batch (order-free entity runs in their own buffers) draws through the uploader: every one of its draws
        // is a barrier here, so an open run is drawn before it
        return Feature.TAG_BATCH.on() && (ready > 0 || ready == 0 && ready()) && buffer != null && buffer.getClass() == MultiBufferSource.BufferSource.class
                && buffer == Minecraft.getInstance().renderBuffers().bufferSource() && RenderSystem.isOnRenderThread();
    }

    /**
     * Start of vanilla's name tag body: {@code pose} is the matrix the tag's text uses, the text spans {@code x0..x1}
     * by {@code y0..y1} in its units (background included).
     */
    public static void beginTag(MultiBufferSource.BufferSource buffer, Matrix4f pose, float x0, float y0, float x1, float y1) {
        inTag = false;
        float[] r = rect(pose, x0, y0, x1, y1);
        if (source != null) {
            if (r == null || buffer != source || tags >= MAX_TAGS || !disjoint(r)) {
                if (r != null && buffer == source && tags < MAX_TAGS) {
                    overlaps++;
                }
                close(r == null ? "unbounded tag" : buffer != source ? "other source" : tags >= MAX_TAGS ? "full" : "overlap");
            }
        }
        if (r == null) {
            tagsVanilla++;
            return;
        }
        if (source == null) {
            source = buffer;
            tags = 0;
            runs++;
        }
        System.arraycopy(r, 0, RECTS, tags * 4, 4);
        tags++;
        inTag = true;
        batchIndex = -1;
    }

    public static void endTag() {
        if (inTag) {
            tagsMerged++;
        }
        inTag = false;
    }

    /** Set by the buffer source when {@code getBuffer} starts a new builder, read when it returns. */
    public static boolean fresh;

    /** Vanilla's name tag body is running but this tag is not merged (another source, outline, unbounded). */
    public static void notTag() {
        inTag = false;
    }

    /** {@code getBuffer} on {@code buffer} returned {@code builder}. */
    public static void afterRequest(MultiBufferSource.BufferSource buffer, RenderType type, Object builder) {
        boolean isNew = fresh;
        fresh = false;
        if (source == null || buffer != source) {
            return;
        }
        if (!inTag) {
            if (builder instanceof BufferBuilder b && BUILDERS.containsKey(b)) {
                close("request outside a tag"); // something else is about to add to a batch of the run
            }
            return;
        }
        if (isNew) {
            batchIndex++;
            boolean ok;
            if (tags == 1) {
                ok = batchIndex == PATTERN.size();
                if (ok) {
                    PATTERN.add(type);
                    BATCHES.add(new Batch(type));
                }
            } else {
                ok = batchIndex < PATTERN.size() && PATTERN.get(batchIndex) == type;
            }
            if (ok && builder instanceof BufferBuilder b) {
                BUILDERS.put(b, batchIndex);
            } else {
                close("batch sequence differs");
                tagsVanilla++;
            }
        } else if (!(builder instanceof BufferBuilder b) || !BUILDERS.containsKey(b)) {
            // adding to a batch that did not start in this run (other text drawn before): not ours to move
            close("batch from before the run");
            tagsVanilla++;
        }
    }

    /**
     * Vanilla is about to draw {@code builder} of {@code type}. Returns true when the batch was taken into the run
     * instead (the caller then skips the draw, as vanilla would have finished with it).
     */
    public static boolean beforeDraw(MultiBufferSource.BufferSource buffer, RenderType type, BufferBuilder builder) {
        if (source == null || drawing) {
            return false;
        }
        if (buffer != source || !inTag) {
            close(buffer != source ? "draw from another source" : "draw outside a tag");
            return false;
        }
        Integer idx = BUILDERS.get(builder);
        if (idx == null && !taken && tags == 1 && batchIndex < 0) {
            passThrough = true; // what was pending before the first tag: vanilla draws it now, as always
            return false;
        }
        // the state every taken batch would have been drawn with: the first one's, and each later one must see the same
        if (idx == null || PATTERN.get(idx) != type || (taken && !sameState())) {
            close(idx == null ? "draw of an unknown batch" : PATTERN.get(idx) != type ? "type differs" : "state changed");
            return false;
        }
        if (!taken) {
            snapshot();
        }
        BUILDERS.remove(builder);
        MeshData md = builder.build();
        if (md != null) {
            try (md) {
                Batch b = BATCHES.get(idx);
                ByteBuffer v = md.vertexBuffer();
                int n = v.remaining();
                long dst = b.bytes.reserve(n);
                MemoryUtil.memCopy(MemoryUtil.memAddress(v), dst, n);
                b.vertices += md.drawState().vertexCount();
                b.parts++;
                taken = true;
            }
        }
        return true;
    }

    /** True while vanilla draws a batch the run lets through (its own draw must not end the run). */
    private static boolean passThrough;

    /** The buffer source finished a batch (drawn or taken). */
    public static void afterDraw() {
        passThrough = false;
    }

    /** Anything else is about to draw or change the target: draw the run first (no-op without one). */
    public static void barrier() {
        barrier("barrier");
    }

    public static void barrier(String why) {
        if (source != null && !drawing && !passThrough) {
            close(why);
        }
    }

    /** Why runs ended. */
    private static final java.util.Map<String, long[]> REASONS = new java.util.TreeMap<>();

    private static void close(String why) {
        if (source == null || drawing) {
            return;
        }
        long[] c = REASONS.computeIfAbsent(why, k -> new long[1]);
        c[0]++;
        close();
    }

    /** Draws the collected batches in sequence order with the state they were collected under, then forgets the run. */
    public static void close() {
        if (source == null || drawing) {
            return;
        }
        drawing = true;
        boolean clean = false;
        try {
            if (taken) {
                drawRun();
            }
            clean = true;
        } catch (Throwable t) {
            Guard.fail(Feature.TAG_BATCH, t);
        } finally {
            for (Batch b : BATCHES) {
                b.release(clean);
            }
            BATCHES.clear();
            PATTERN.clear();
            BUILDERS.clear();
            source = null;
            tags = 0;
            taken = false;
            drawing = false;
            inTag = false;
        }
    }

    private static void drawRun() {
        // the state of the moment vanilla would have drawn, then the state of now back (TagBatchGl)
        TagBatchGl.drawWithSnapshot(() -> {
            if (sortBuffer == null) {
                sortBuffer = new ByteBufferBuilder(4096);
            }
            for (Batch b : BATCHES) {
                if (b.vertices == 0) {
                    continue;
                }
                ByteBufferBuilder.Result res = b.bytes.build();
                if (res == null) {
                    continue;
                }
                VertexFormat.Mode mode = b.type.mode();
                MeshData md = new MeshData(res, new MeshData.DrawState(b.type.format(), b.vertices, mode.indexCount(b.vertices), mode,
                        VertexFormat.IndexType.least(b.vertices)));
                if (b.type.sortOnUpload()) {
                    md.sortForUpload(sortBuffer, TagBatchGl.sorting());
                }
                b.type.draw(md);
                drawsSaved += b.parts - 1;
            }
        });
    }

    private static void snapshot() {
        TagBatchGl.snapshot();
    }

    private static boolean sameState() {
        return TagBatchGl.same();
    }

    /** Window pixel rectangle of the tag's text area, grown by a margin; null when it cannot be bounded. */
    private static float[] rect(Matrix4f pose, float x0, float y0, float x1, float y1) {
        Matrix4f m = TagBatchGl.viewProjection(TMP).mul(pose);
        // the viewport the draws will use (a viewport change ends the run)
        float w = TagBatchGl.viewportWidth();
        float h = TagBatchGl.viewportHeight();
        if (w <= 0 || h <= 0) {
            return null;
        }
        float minX = Float.POSITIVE_INFINITY;
        float minY = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY;
        float maxY = Float.NEGATIVE_INFINITY;
        for (int c = 0; c < 4; c++) {
            V.set((c & 1) == 0 ? x0 : x1, (c & 2) == 0 ? y0 : y1, 0.0F, 1.0F);
            m.transform(V);
            if (!(V.w > 1.0E-3F) || !Float.isFinite(V.x) || !Float.isFinite(V.y)) {
                return null;
            }
            float px = (V.x / V.w * 0.5F + 0.5F) * w;
            float py = (V.y / V.w * 0.5F + 0.5F) * h;
            minX = Math.min(minX, px);
            minY = Math.min(minY, py);
            maxX = Math.max(maxX, px);
            maxY = Math.max(maxY, py);
        }
        if (maxX - minX > 4 * w || maxY - minY > 4 * h) {
            return null;
        }
        return new float[]{minX - MARGIN_PX, minY - MARGIN_PX, maxX + MARGIN_PX, maxY + MARGIN_PX};
    }

    private static boolean disjoint(float[] r) {
        for (int i = 0; i < tags; i++) {
            int o = i * 4;
            if (r[0] < RECTS[o + 2] && r[2] > RECTS[o] && r[1] < RECTS[o + 3] && r[3] > RECTS[o + 1]) {
                return false;
            }
        }
        return true;
    }

    private static synchronized boolean ready() {
        if (ready != 0) {
            return ready > 0;
        }
        String own = Foreign.touchingAny(java.util.Set.of("renderNameTag"), "net.minecraft.client.renderer.entity.EntityRenderer");
        if (own == null) {
            own = Foreign.touchingAny(java.util.Set.of("drawInBatch", "drawInternal", "renderText", "renderChar", "accept", "finish", "render", "renderEffect",
                            "getBuffer", "endBatch", "endLastBatch"),
                    "net.minecraft.client.gui.Font", "net.minecraft.client.gui.Font$StringRenderOutput", "net.minecraft.client.gui.font.glyphs.BakedGlyph",
                    "net.minecraft.client.renderer.MultiBufferSource$BufferSource");
        }
        if (own != null) {
            ready = -1;
            Guard.disable(Feature.TAG_BATCH, "another mod changes name tag or text drawing (" + own + ")");
            return false;
        }
        ready = 1;
        return true;
    }

    /**
     * A barrier where the caller has already bound its own program, vertex array and textures (VertexBuffer.draw,
     * BufferUploader.draw): those bindings are put back after the run's draws as well.
     */
    public static void barrierDeep() {
        if (source == null || drawing || passThrough) {
            return;
        }
        if (!taken) {
            close("deep barrier");
            return;
        }
        TagBatchGl.Bindings saved = TagBatchGl.saveBindings();
        close("deep barrier");
        TagBatchGl.restoreBindings(saved);
    }

    /** A raw element draw with nothing of ours open around it (another renderer's own GL path). */
    public static void rawDraw() {
        if (source != null && !drawing && !passThrough) {
            barrierDeep();
        }
    }

    public static String stats() {
        StringBuilder why = new StringBuilder();
        REASONS.forEach((k, v) -> why.append(why.length() == 0 ? "" : ", ").append(k).append(' ').append(v[0]));
        return String.format(java.util.Locale.ROOT, "name tag batching %s: %d tags in %d runs, %d drawn by vanilla, %d overlaps, %d draw calls saved; runs ended by: %s",
                Feature.TAG_BATCH.on() ? "on" : "off", tagsMerged, runs, tagsVanilla, overlaps, drawsSaved, why);
    }
}
