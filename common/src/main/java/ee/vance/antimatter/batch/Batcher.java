package ee.vance.antimatter.batch;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexFormat;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.replay.TypeInfo;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.neoforged.neoforge.client.GlStateBackup;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

/**
 * B0, exact form, with entity boundaries.
 *
 * <p>Vanilla's main buffer source has one open shared run at a time and draws it at the next render type switch.
 * Here an order-free type's run (no blending, depth test LEQUAL with depth write, no logic op, not sorted:
 * {@link TypeInfo}) is not drawn at the switch: its vertices are copied onto that type's merged store, and later runs
 * of the same type from other entities are appended, so one draw call carries many entities.
 *
 * <p>Rules that keep the frame pixel exact:
 * <ul>
 * <li><b>One open run, like vanilla.</b> The run the caller writes into is a fresh builder holding only the current
 *     vanilla run. Flush points that vanilla does not treat as a switch (an immediate or retained draw, another
 *     buffer source, a framebuffer, viewport, scissor, clear, program or uniform change) draw only the closed runs
 *     and leave the open one open, as vanilla does. So a consumer held across such a point keeps working.</li>
 * <li><b>Entity boundaries, runs merged by position.</b> Inside one entity's or block entity's render, its n-th
 *     run goes to the store of (type, n), and stores draw by position first: every entity's first run, then every
 *     second run, and so on. So the runs of one entity always draw in its own order (equal-depth overlays: trims
 *     over the armour piece, villager clothes over the body), and only runs of different entities change places,
 *     where the depth test decides. Outside any boundary nothing is merged at all.</li>
 * <li><b>Everything else draws before them.</b> A blended or sorted run, a fixed sheet, other sources, every draw and
 *     state point listed above draws the closed runs first, as vanilla had drawn them at their switches.</li>
 * </ul>
 * Steps aside when ImmediatelyFast is loaded (it batches this itself), under Iris (its own buffered source) and while an
 * Antimatter Shaders pack is on (per-entity uniforms per draw).
 * Render thread only.
 */
public final class Batcher {
    /** Stores (type and position) at most; past it, runs stay vanilla's. */
    private static final int MAX_STORES = 512;
    /** Positions inside one boundary; a longer entity draws what is pending and starts again at 0. */
    private static final int K_MAX = 48;

    private static boolean active;
    private static Boolean stepAside;
    private static Object main;
    private static final IdentityHashMap<RenderType, Boolean> ORDER_FREE = new IdentityHashMap<>();

    /** Closed runs of one type at one position inside their entities, concatenated; drawn as one mesh. */
    private static final class Merged {
        final RenderType type;
        final int k;
        final ByteBufferBuilder buf;
        int vertices;
        boolean listed;
        long lastUse;

        Merged(RenderType type, int k) {
            this.type = type;
            this.k = k;
            this.buf = new ByteBufferBuilder(Math.max(1024, Math.min(type.bufferSize(), 65536)));
        }
    }

    private static final IdentityHashMap<RenderType, Merged[]> MERGED = new IdentityHashMap<>();
    private static int stores;
    /** Stores with content since the last flush, by position, each in first-use order. */
    @SuppressWarnings("unchecked")
    private static final ArrayList<Merged>[] SLOTS = new ArrayList[K_MAX];
    private static int maxSlot = -1;
    /** Next position inside the current boundary (outermost entity or block entity render). */
    private static int seq;
    private static int depth;
    private static boolean closedContent;

    static {
        for (int i = 0; i < K_MAX; i++) {
            SLOTS[i] = new ArrayList<>();
        }
    }

    private static RenderType openType;
    private static Merged openStore;
    private static BufferBuilder openBuilder;
    private static ByteBufferBuilder run;

    private static boolean flushing;
    private static long frame;

    // stats
    private static long frameRuns;
    private static long frameDraws;
    private static long frameOrderFlushes;
    private static long sumRuns;
    private static long sumDraws;
    private static long sumOrderFlushes;
    private static long statFrames;

    private Batcher() {
    }

    public static boolean active() {
        return active && !flushing;
    }

    public static boolean flushing() {
        return flushing;
    }

    public static boolean isMain(Object src) {
        if (main == null) {
            main = Minecraft.getInstance().renderBuffers().bufferSource();
        }
        return src == main;
    }

    /** Order-free and consolidating: its runs may merge across entities. */
    public static boolean orderFree(RenderType type) {
        Boolean b = ORDER_FREE.get(type);
        if (b == null) {
            if (ORDER_FREE.size() > 4096) {
                ORDER_FREE.clear();
            }
            b = type.canConsolidateConsecutiveGeometry() && TypeInfo.isOrderFree(type);
            ORDER_FREE.put(type, b);
        }
        return b;
    }

    public static boolean isOpen(RenderType type) {
        return openType == type && openBuilder != null;
    }

    /** The open run continues (same type again): this boundary's later runs come after it. */
    public static BufferBuilder continueRun() {
        if (depth > 0 && openStore != null && seq <= openStore.k) {
            seq = openStore.k + 1;
        }
        return openBuilder;
    }

    /** Anything not drawn yet: closed merged runs or an open run. */
    public static boolean hasPending() {
        return closedContent || openType != null;
    }

    /** Closed runs only (what foreign draw points must draw first). */
    public static boolean hasClosed() {
        return closedContent;
    }

    // ------------------------------------------------------------------ boundaries

    public static void boundaryBegin() {
        if (depth++ == 0) {
            seq = 0;
        }
    }

    public static void boundaryEnd() {
        if (depth > 0) {
            depth--;
        }
    }

    // ------------------------------------------------------------------ the main source

    /**
     * getBuffer for an order-free type that is not the open run. Returns the new open builder, or null to let vanilla
     * handle it (type cap reached).
     */
    public static BufferBuilder openRun(BatchSource src, RenderType type) {
        // vanilla's switch: the open run ends here (ours is sealed, a non order-free one is drawn)
        sealOpen(src);
        src.antimatter$endShared();
        int k;
        if (depth == 0) {
            // no boundary known: keep vanilla's order exactly, merge nothing
            if (closedContent) {
                drawMerged(src);
            }
            k = 0;
        } else {
            if (seq >= K_MAX) {
                // a very long entity: draw what is pending (all closed now), positions start again
                if (closedContent) {
                    drawMerged(src);
                }
                frameOrderFlushes++;
                seq = 0;
            }
            k = seq++;
        }
        Merged m = store(type, k);
        if (m == null) {
            // store cap: this run stays vanilla's, after everything pending
            if (closedContent) {
                drawMerged(src);
            }
            return null;
        }
        if (!m.listed) {
            m.listed = true;
            SLOTS[k].add(m);
            maxSlot = Math.max(maxSlot, k);
        }
        m.lastUse = frame;
        if (run == null) {
            run = new ByteBufferBuilder(65536);
        }
        openBuilder = new BufferBuilder(run, type.mode(), type.format());
        openType = type;
        openStore = m;
        src.antimatter$put(type, openBuilder);
        frameRuns++;
        return openBuilder;
    }

    private static Merged store(RenderType type, int k) {
        Merged[] a = MERGED.get(type);
        if (a == null) {
            a = new Merged[4];
            MERGED.put(type, a);
        }
        if (k >= a.length) {
            a = java.util.Arrays.copyOf(a, Math.min(K_MAX, Math.max(k + 1, a.length * 2)));
            MERGED.put(type, a);
        }
        Merged m = a[k];
        if (m == null) {
            if (stores >= MAX_STORES) {
                return null;
            }
            m = new Merged(type, k);
            a[k] = m;
            stores++;
        }
        return m;
    }

    /** A vanilla switch or end point: the open run ends and everything is drawn, in order. */
    public static void closeAll(BatchSource src) {
        if (flushing) {
            return;
        }
        sealOpen(src);
        if (closedContent) {
            drawMerged(src);
        }
    }

    /** A point that is not a switch for the main source: draw the closed runs, keep the open one. */
    public static void drawClosed(BatchSource src) {
        if (!flushing && closedContent) {
            drawMerged(src);
        }
    }

    /** The open run becomes a closed one: its vertices move onto its type's merged store. */
    private static void sealOpen(BatchSource src) {
        if (openType == null) {
            return;
        }
        RenderType type = openType;
        BufferBuilder b = openBuilder;
        Merged m = openStore;
        openType = null;
        openBuilder = null;
        openStore = null;
        src.antimatter$forget(type);
        MeshData mesh = b.build();
        if (mesh == null) {
            return;
        }
        try {
            ByteBuffer vb = mesh.vertexBuffer();
            int bytes = vb.remaining();
            long dst = m.buf.reserve(bytes);
            MemoryUtil.memCopy(MemoryUtil.memAddress(vb), dst, bytes);
            m.vertices += mesh.drawState().vertexCount();
            closedContent = true;
        } finally {
            mesh.close();
        }
    }

    private static void drawMerged(BatchSource src) {
        flushing = true;
        try {
            for (int k = 0; k <= maxSlot; k++) {
                ArrayList<Merged> slot = SLOTS[k];
                for (int i = 0, n = slot.size(); i < n; i++) {
                    drawStore(slot.get(i));
                }
                slot.clear();
            }
            maxSlot = -1;
            closedContent = false;
            if (openStore != null) {
                openStore.listed = true;
                SLOTS[openStore.k].add(openStore);
                maxSlot = openStore.k;
            }
        } finally {
            flushing = false;
        }
    }

    private static void drawStore(Merged m) {
        m.listed = false;
        if (m.vertices == 0) {
            return;
        }
        int n = m.vertices;
        m.vertices = 0;
        ByteBufferBuilder.Result r = m.buf.build();
        if (r != null) {
            VertexFormat.Mode mode = m.type.mode();
            m.type.draw(new MeshData(r, new MeshData.DrawState(m.type.format(), n, mode.indexCount(n), mode, VertexFormat.IndexType.least(n))));
            frameDraws++;
        }
    }

    // ------------------------------------------------------------------ flush from an arbitrary draw point

    private static final GlStateBackup SAVED = new GlStateBackup();
    private static final int[] TEX = new int[12];
    private static final int[] UNITS = new int[4];
    private static final ShaderBox PREV_SHADER = new ShaderBox();
    private static final String[] SAMPLER_NAMES = new String[12];
    private static final Object[] SAMPLER_VALUES = new Object[12];
    private static final boolean[] SAMPLER_SET = new boolean[12];

    static {
        for (int i = 0; i < SAMPLER_NAMES.length; i++) {
            SAMPLER_NAMES[i] = "Sampler" + i;
        }
    }

    private static final class ShaderBox implements Supplier<ShaderInstance> {
        ShaderInstance value;

        @Override
        public ShaderInstance get() {
            return value;
        }
    }

    /**
     * Another draw, another source, or a state change the closed runs must not see is about to happen: draw the
     * closed runs, keep the open one, then put back every piece of GL and RenderSystem state a render type may touch
     * (including the caller's shader sampler table: this can run inside someone's ShaderInstance.apply()).
     */
    public static void flushBeforeForeignDraw() {
        if (!closedContent || flushing || !RenderSystem.isOnRenderThread() || !(main instanceof BatchSource src)
                || ee.vance.antimatter.gui.IconAtlas.capturing) {
            // a GUI icon capture renders into its own target: the main source's runs wait for the next point
            return;
        }
        boolean saved = false;
        ShaderInstance prevShader = null;
        Map<String, Object> samplers = null;
        int prevActive = 0;
        int prevProgram = 0;
        int prevVao = 0;
        int prevArray = 0;
        int prevDraw = 0;
        int prevRead = 0;
        Matrix4f tex = null;
        try {
            RenderSystem.backupGlState(SAVED);
            prevShader = RenderSystem.getShader();
            for (int i = 0; i < TEX.length; i++) {
                TEX[i] = RenderSystem.getShaderTexture(i);
            }
            if (prevShader instanceof ee.vance.antimatter.mixin.batch.BatchShaderAccess access) {
                samplers = access.antimatter$samplerMap();
                for (int i = 0; i < SAMPLER_NAMES.length; i++) {
                    SAMPLER_SET[i] = samplers.containsKey(SAMPLER_NAMES[i]);
                    SAMPLER_VALUES[i] = samplers.get(SAMPLER_NAMES[i]);
                }
            }
            prevActive = GlStateManager._getActiveTexture();
            for (int i = 0; i < UNITS.length; i++) {
                GlStateManager._activeTexture(GL13.GL_TEXTURE0 + i);
                UNITS[i] = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            }
            GlStateManager._activeTexture(prevActive);
            prevProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
            prevVao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
            prevArray = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
            prevDraw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
            prevRead = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
            tex = new Matrix4f(RenderSystem.getTextureMatrix());
            saved = true;
            drawClosed(src);
        } catch (Throwable t) {
            fail(t);
        } finally {
            if (saved) {
                restore(prevShader, samplers, prevActive, prevProgram, prevVao, prevArray, prevDraw, prevRead, tex);
            }
        }
    }

    /** Puts back what flushBeforeForeignDraw saved, also after a failure, so the caller's prepared draw is intact. */
    private static void restore(ShaderInstance prevShader, Map<String, Object> samplers, int prevActive, int prevProgram,
                                int prevVao, int prevArray, int prevDraw, int prevRead, Matrix4f tex) {
        try {
            RenderSystem.restoreGlState(SAVED);
            PREV_SHADER.value = prevShader;
            RenderSystem.setShader(PREV_SHADER);
            PREV_SHADER.value = null;
            for (int i = 0; i < TEX.length; i++) {
                RenderSystem.setShaderTexture(i, TEX[i]);
            }
            for (int i = 0; i < UNITS.length; i++) {
                GlStateManager._activeTexture(GL13.GL_TEXTURE0 + i);
                GlStateManager._bindTexture(UNITS[i]);
            }
            GlStateManager._activeTexture(prevActive);
            if (GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING) != prevDraw) {
                GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, prevDraw);
            }
            if (GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING) != prevRead) {
                GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, prevRead);
            }
            RenderSystem.setTextureMatrix(tex);
            GlStateManager._glUseProgram(prevProgram);
            BufferUploader.invalidate();
            GlStateManager._glBindVertexArray(prevVao);
            GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, prevArray);
            if (samplers != null) {
                for (int i = 0; i < SAMPLER_NAMES.length; i++) {
                    if (SAMPLER_SET[i]) {
                        samplers.put(SAMPLER_NAMES[i], SAMPLER_VALUES[i]);
                    } else {
                        samplers.remove(SAMPLER_NAMES[i]);
                    }
                    SAMPLER_VALUES[i] = null;
                }
            }
        } catch (Throwable t) {
            fail(t);
        }
    }

    // ------------------------------------------------------------------ frame

    /** Frame end: closed runs never cross into the next frame; decide whether the next frame batches. */
    public static void endFrame() {
        try {
            if (closedContent) {
                flushBeforeForeignDraw();
            }
            depth = 0;
            sumRuns += frameRuns;
            sumDraws += frameDraws;
            sumOrderFlushes += frameOrderFlushes;
            statFrames++;
            frameRuns = 0;
            frameDraws = 0;
            frameOrderFlushes = 0;
            frame++;
            if ((frame & 1023) == 0) {
                trim();
            }
            // a shader pack sets per-entity uniforms (entityId, blockEntityId) per draw: runs of different entities stay apart
            boolean next = Feature.BATCH.on() && !stepAside() && !ee.vance.antimatter.api.ShaderBridge.packActive();
            if (!next && openType != null && main instanceof BatchSource src) {
                // switching off: the open run goes back to vanilla's care as a normal draw
                closeAll(src);
            }
            active = next;
        } catch (Throwable t) {
            fail(t);
        }
    }

    private static boolean stepAside() {
        if (stepAside == null) {
            String who = null;
            try {
                var list = net.neoforged.fml.ModList.get();
                if (list.isLoaded("immediatelyfast")) {
                    who = "ImmediatelyFast batches the buffer sources";
                } else if (list.isLoaded("iris") || list.isLoaded("oculus")) {
                    who = "Iris uses its own buffered source";
                }
            } catch (Throwable t) {
                who = null;
            }
            if (who != null) {
                Log.info("Batching steps aside: " + who);
            }
            stepAside = who != null;
        }
        return stepAside;
    }

    /** Stores of types not used for a while go back (entity textures come and go). */
    private static void trim() {
        Iterator<Map.Entry<RenderType, Merged[]>> it = MERGED.entrySet().iterator();
        while (it.hasNext()) {
            Merged[] a = it.next().getValue();
            boolean any = false;
            for (int k = 0; k < a.length; k++) {
                Merged m = a[k];
                if (m == null) {
                    continue;
                }
                if (m.vertices == 0 && !m.listed && m != openStore && frame - m.lastUse > 1024) {
                    a[k] = null;
                    m.buf.close();
                    stores--;
                } else {
                    any = true;
                }
            }
            if (!any) {
                it.remove();
            }
        }
    }

    public static void fail(Throwable t) {
        active = false;
        Guard.fail(Feature.BATCH, t);
        boolean drawn = false;
        try {
            if (main instanceof BatchSource src) {
                flushing = false;
                closeAll(src);
                drawn = true;
            }
        } catch (Throwable ignored) {
            // cannot draw them: drop them, and never leave a builder handed out by the main source
        }
        if (!drawn) {
            if (openType != null && main instanceof BatchSource src) {
                src.antimatter$forget(openType);
            }
            openType = null;
            openBuilder = null;
            openStore = null;
            for (Merged[] a : MERGED.values()) {
                for (Merged m : a) {
                    if (m == null) {
                        continue;
                    }
                    m.vertices = 0;
                    m.listed = false;
                    try {
                        ByteBufferBuilder.Result r = m.buf.build();
                        if (r != null) {
                            r.close();
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }
            for (ArrayList<Merged> slot : SLOTS) {
                slot.clear();
            }
            maxSlot = -1;
            closedContent = false;
        }
        flushing = false;
    }

    public static String statsLine() {
        double runs = statFrames == 0 ? 0 : (double) sumRuns / statFrames;
        double draws = statFrames == 0 ? 0 : (double) sumDraws / statFrames;
        double order = statFrames == 0 ? 0 : (double) sumOrderFlushes / statFrames;
        sumRuns = sumDraws = sumOrderFlushes = statFrames = 0;
        return String.format(Locale.ROOT, "%s, %.1f runs merged into %.1f draws per frame (%.1f long-entity flushes), %d types, %d stores",
                active ? "on" : (stepAside != null && stepAside ? "stepped aside" : "off"), runs, draws, order, MERGED.size(), stores)
                + (Feature.EMPTY_BATCH.onAtStart() ? EmptyBatch.stats() : "");
    }
}
