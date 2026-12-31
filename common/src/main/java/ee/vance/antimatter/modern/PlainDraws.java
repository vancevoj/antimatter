package ee.vance.antimatter.modern;

import com.mojang.blaze3d.pipeline.PipelineCache;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.IndexType;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Log;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.DynamicGpuData;
import net.minecraft.client.renderer.ShaderDefines;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.oit.OitStage;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.opengl.GL33C;
import org.lwjgl.system.MemoryUtil;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Land on OpenGL where the game may not use indirect draws: Intel's built-in graphics, old cards, Macs. There the game
 * draws every section by itself, thousands of calls, each with settings of its own. Here a whole layer goes out in a few
 * calls that plain OpenGL 3.3 has: up to {@link #window()} sections share one block of settings, and a vertex finds its
 * section in the upper bits of its number.
 */
public final class PlainDraws extends ChunkSectionsToRender {
    /** Vertices of one section: 2^20 are more than a section can hold (4 MB of faces). */
    private static final int BITS = 20;
    /** Bytes of one section in our block of settings, and in the places SectionDraws keeps. */
    private static final int WORDS = 32, PLACE = DynamicGpuData.CHUNK_SECTION_UBO_SIZE;
    private static final String SWITCH = "ANTIMATTER_SECTIONS";
    private static final Map<RenderPipeline, RenderPipeline> OURS = new IdentityHashMap<>();
    private static int window;
    /** The shader file was the known one, so our pipelines can be made from it. */
    private static boolean text;

    /** One call: a stretch of the lists below with one heap, one index buffer, one block of settings; and, in the second step, whose boxes decide about it. */
    record Run(GpuBufferSlice heap, GpuBufferSlice index, IndexType type, int from, int count, GpuBufferSlice block, int cell) {
    }

    private static long counts, bases, starts, firsts;
    private static int room;
    /** What a place in the index buffer was multiplied with when {@link #starts} was written, for draws from the shared list of quads. */
    private static int unit;

    private final Map<ChunkSectionLayer, List<Run>> runs;
    /** The second step: runs that are drawn only when a pixel of their boxes could show (null: the first step). */
    private final GlQueries.Cells cells;
    private boolean asked;

    private PlainDraws(GpuBufferSlice transform, Map<ChunkSectionLayer, List<Run>> runs, int largest, GlQueries.Cells cells) {
        super(transform, largest);
        this.runs = runs;
        this.cells = cells;
    }

    /** Whether land can be drawn this way: the game's own shader text, several draws in one call. */
    static boolean ready() {
        if (able()) return true;
        if (!told) {
            told = true;
            Log.warn("Terrain: this graphics card takes no draw lists, and " + (text ? "its driver no other way either" : "the shader text of land is not the known one") + ", so the game draws every section by itself");
        }
        return false;
    }

    private static boolean told;

    private static boolean able() {
        return text && RenderSystem.getDevice().getDeviceInfo().features().multiDrawDirectSeparate() && window() >= 8;
    }

    /** Sections in one block of settings, a power of two. */
    static int window() {
        if (window == 0) window = Occlusion.vulkan() ? 1 : Integer.highestOneBit(Math.min(1 << 31 - BITS, GL33C.glGetInteger(GL33C.GL_MAX_UNIFORM_BLOCK_SIZE) / WORDS));
        return window;
    }

    // ---- shaders

    /** chunksection.glsl: next to the settings of one section, a block with many of them. The rest of the shader stays as it is. */
    static String include(String source) {
        String one = """
                layout(std140) uniform ChunkSection {
                    ivec3 ChunkPosition;
                    float ChunkVisibility;
                    ivec2 BufferStartOffsets;
                };
                """;
        text = source.contains(one) && PLACE == 24;
        if (!text) return source;
        return source.replace(one, "#ifdef " + SWITCH + "\n" + """
                layout(std140) uniform ChunkSection {
                    ivec4 AntimatterSections[ANTIMATTER_SECTIONS];
                };
                #define ChunkPosition (AntimatterSections[(gl_VertexIndex >> 20) * 2].xyz)
                #define ChunkVisibility intBitsToFloat(AntimatterSections[(gl_VertexIndex >> 20) * 2].w)
                #define BufferStartOffsets (AntimatterSections[(gl_VertexIndex >> 20) * 2 + 1].xy)
                #else
                """ + one + "#endif\n");
    }

    private static RenderPipeline ours(RenderPipeline p) {
        RenderPipeline q = OURS.get(p);
        if (q != null) return q;
        Map<String, String> values = new HashMap<>(p.getShaderDefines().values());
        values.put(SWITCH, String.valueOf(window() * 2));
        q = new RenderPipeline(p.getLocation().withSuffix("_antimatter"), p.getShaders(), new ShaderDefines(values, p.getShaderDefines().flags()), p.getBindGroupLayouts(),
                p.getColorTargetStates().toArray(new com.mojang.renderpearl.api.pipeline.ColorTargetState[0]), p.getDepthStencilState(), p.getPolygonMode(), p.isCull(),
                p.getVertexFormatBindings().toArray(new com.mojang.blaze3d.vertex.VertexFormat[0]), p.getPrimitiveTopology(), p.pushConstantSize());
        OURS.put(p, q);
        return q;
    }

    /** While loading: our pipelines are made instead of the ones they replace. */
    public static Stream<PipelineCache.Key> prepare(Stream<PipelineCache.Key> all) {
        if (!Feature.TERRAIN.on() || !able()) return all;
        return all.map(k -> k.pipeline().getBindGroupLayouts().contains(BindGroupLayouts.CHUNK_SECTION) ? new PipelineCache.Key(ours(k.pipeline()), k.subpass()) : k);
    }

    // ---- lists

    /** Settings of the sections drawn, next to each other in the order they are drawn, in three buffers that take turns. */
    private static final GpuBuffer[] BLOCKS = new GpuBuffer[3];
    private static int turn, blockRoom;
    private static long blocks;

    // ---- the list SectionDraws handed over last
    private static ChunkSectionLayer[] layers;
    private static List<GpuBuffer> heaps;
    private static List<SectionDraws.Group> groups;
    private static int total, opaque;
    private static long places;
    private static boolean changed;

    // ---- what became of it
    private static Map<ChunkSectionLayer, List<Run>> first, second;
    private static GlQueries.Cells madeCells;
    private static boolean madeSplit;
    private static PlainDraws next;

    /** A new list (commands: indices, 1, first index, 0, number of the place), or new visibility in the places. */
    static void list(ChunkSectionLayer[] layers, List<GpuBuffer> heaps, List<SectionDraws.Group> groups, int total, int opaque, long places) {
        PlainDraws.layers = layers;
        PlainDraws.heaps = heaps;
        PlainDraws.groups = groups;
        PlainDraws.total = total;
        PlainDraws.opaque = opaque;
        PlainDraws.places = places;
        changed = true;
    }

    /** What this frame draws; {@link #second} has the rest. */
    static PlainDraws frame(GpuBufferSlice transform, int largest, Vec3 camera, boolean known) {
        boolean split = known && GlQueries.frame(camera, opaque, total);
        if (changed || split != madeSplit || split && GlQueries.news()) make(split, camera);
        next = split && !GlQueries.settled() ? new PlainDraws(transform, second, largest, madeCells) : null;
        return new PlainDraws(transform, first, largest, null);
    }

    /** The rest of the land, or null: nothing of it can show, or there is none. */
    static PlainDraws second() {
        PlainDraws n = next;
        next = null;
        return n;
    }

    private static Map<ChunkSectionLayer, List<Run>> empty() {
        Map<ChunkSectionLayer, List<Run>> m = new EnumMap<>(ChunkSectionLayer.class);
        for (ChunkSectionLayer l : layers) m.put(l, new ArrayList<>());
        return m;
    }

    /** Writes commands one after the other and cuts them into calls. */
    private static final class Writer {
        final int w = window();
        final GpuBuffer infos;
        int at, n, before = -1, begin, block = -1, cell = -1;
        SectionDraws.Group g;
        GpuBufferSlice heap, index;
        IndexType type;
        List<Run> to;

        Writer(GpuBuffer infos) {
            this.infos = infos;
        }

        void group(SectionDraws.Group g, Map<ChunkSectionLayer, List<Run>> runs) {
            cut();
            this.g = g;
            heap = heaps.get(g.heap).slice();
            index = g.index < 0 ? null : heaps.get(g.index).slice();
            type = g.index < 0 ? null : IndexType.values()[g.type];
            to = runs.get(layers[g.layer]);
        }

        void cut() {
            if (at > begin) to.add(new Run(heap, index, type, begin, at - begin, infos.slice((long) block * w * WORDS, (long) w * WORDS), cell));
            begin = at;
            block = -1;
        }

        void add(int i) {
            int place = g.c[i * 5 + 4], first = g.c[i * 5 + 2];
            if (place != before) { // runs of faces of one section share its settings
                before = place;
                long from = places + (long) place * PLACE, to = blocks + (long) n * WORDS;
                MemoryUtil.memPutLong(to, MemoryUtil.memGetLong(from));
                MemoryUtil.memPutLong(to + 8, MemoryUtil.memGetLong(from + 8));
                // The section's place in the heap, so that the vertex number, section bits included, leads to the right face: four vertices and two units of 16 bytes a face.
                MemoryUtil.memPutInt(to + 16, MemoryUtil.memGetInt(from + 16) - ((n & w - 1) << BITS - 2) * 2);
                MemoryUtil.memPutInt(to + 20, MemoryUtil.memGetInt(from + 20));
                n++;
            }
            int mine = n - 1;
            if (mine / w != block) {
                cut();
                block = mine / w;
            }
            MemoryUtil.memPutInt(counts + at * 4L, g.c[i * 5]);
            MemoryUtil.memPutInt(bases + at * 4L, (mine & w - 1) << BITS);
            MemoryUtil.memPutInt(firsts + at * 4L, first);
            if (type != null) MemoryUtil.memPutLong(starts + at * 8L, (long) first * type.bytes);
            at++;
        }
    }

    private static void make(boolean split, Vec3 camera) {
        int w = window();
        if (total > room) {
            room = Math.max(8192, total * 2);
            counts = MemoryUtil.nmemReallocChecked(counts, room * 4L);
            bases = MemoryUtil.nmemReallocChecked(bases, room * 4L);
            firsts = MemoryUtil.nmemReallocChecked(firsts, room * 4L);
            starts = MemoryUtil.nmemReallocChecked(starts, room * 8L);
        }
        if (total + w > blockRoom) {
            blockRoom = Math.max(8192, (total + w) * 2) + w - 1 & -w;
            blocks = MemoryUtil.nmemReallocChecked(blocks, (long) blockRoom * WORDS);
        }
        turn = (turn + 1) % 3;
        GpuBuffer infos = BLOCKS[turn];
        if (infos == null || infos.size() < (long) blockRoom * WORDS) {
            if (infos != null) infos.close();
            infos = BLOCKS[turn] = RenderSystem.getDevice().createBuffer(() -> "Antimatter section settings", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, (long) blockRoom * WORDS);
        }
        first = empty();
        second = empty();
        unit = 0;
        Writer o = new Writer(infos);
        GlQueries.Cells cells = split ? GlQueries.sort(layers, groups, total, places, PLACE, camera) : null;
        for (int k = 0; k < groups.size(); k++) {
            SectionDraws.Group g = groups.get(k);
            if (g.count == 0) continue;
            o.group(g, first);
            for (int i = 0; i < g.count; i++) if (cells == null || layers[g.layer] == ChunkSectionLayer.TRANSLUCENT || !cells.later(k, i)) o.add(i);
        }
        o.cut();
        if (cells != null) {
            // Cell by cell, and in each in the order of the list.
            for (int c = 0; c < cells.count; c++) {
                int last = -1;
                for (int q = cells.start[c]; q < cells.start[c + 1]; q++) {
                    int k = cells.group[q];
                    if (k != last) o.group(groups.get(last = k), second);
                    o.cell = c;
                    o.add(cells.command[q]);
                }
                o.cut();
            }
            o.cell = -1;
        }
        if (o.n > 0) RenderSystem.getDevice().createCommandEncoder().writeToBuffer(infos.slice(0, (long) o.n * WORDS), MemoryUtil.memByteBuffer(blocks, o.n * WORDS));
        madeCells = cells;
        madeSplit = split;
        changed = false;
    }

    /** The shared list of quads has two or four bytes an entry, and which is only certain now. */
    private static void starts(int bytes) {
        if (unit == bytes) return;
        unit = bytes;
        for (int s = 0; s < 2; s++) {
            for (List<Run> l : (s == 0 ? first : second).values()) for (Run r : l) if (r.type == null) for (int i = r.from, to = r.from + r.count; i < to; i++) MemoryUtil.memPutLong(starts + i * 8L, (long) MemoryUtil.memGetInt(firsts + i * 4L) * bytes);
        }
    }

    @Override
    protected void render(ChunkSectionLayer layer, RenderPass pass, GpuBuffer quads, IndexType quadType, boolean improvedFog, boolean cloudsInFog, boolean wireframe, OitStage stage, boolean waterMask) {
        List<Run> mine = runs.get(layer);
        if (cells != null && !asked) {
            asked = true;
            GlQueries.ask(cells);
        }
        if (mine.isEmpty()) return;
        pass.setPipeline(RenderSystem.getCompiledPipeline(ours(layer.pipeline(false, improvedFog, cloudsInFog, wireframe, stage, waterMask)), pass.activeSubpass()));
        if (quadType != null) starts(quadType.bytes);
        int cell = -1;
        for (Run r : mine) {
            if (r.cell != cell) cell = GlQueries.only(cells, r.cell);
            pass.setUniform("TerrainVertexBuffer", r.heap);
            pass.setUniform("ChunkSection", r.block);
            pass.setIndexBuffer(r.index == null ? quads : r.index.buffer(), r.type == null ? quadType : r.type);
            pass.multiDrawIndexed(MemoryUtil.memPointerBuffer(starts + r.from * 8L, r.count), MemoryUtil.memIntBuffer(counts + r.from * 4L, r.count), MemoryUtil.memIntBuffer(bases + r.from * 4L, r.count), r.count);
        }
        if (cell >= 0) GlQueries.only(cells, -1);
    }
}
