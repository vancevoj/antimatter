package ee.vance.antimatter.modern;

import com.mojang.blaze3d.pipeline.PipelineCache;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.UniformType;
import ee.vance.antimatter.api.ShaderBridge;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.machine.Machine;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.ShaderDefines;
import org.lwjgl.system.MemoryUtil;

import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Land drawn by a list the CPU writes into the frame itself. The game leaves its list in a buffer for the graphics card
 * to read. Some drivers (Intel under Linux) cannot hand such a list to the hardware when the shader asks for the number
 * of its vertex: they stop the graphics card, let a small program turn the list into commands, stop again, and only then
 * draw, for every list there is. A direct list has no such stops. Its draws carry no number of their own, so the place
 * of a section travels in the upper bits of the vertex number, and the shader of our own pipelines looks it up. The game's
 * pipelines stay as they are for whatever else draws land.
 */
public final class Direct {
    /**
     * Bits of the vertex number that count vertices; the rest is the section's place, from 1 to {@link #WINDOW}. With more places than that (very far view) the number of the instance says which window of them is meant.
     */
    static final int BITS = 19, WINDOW = (1 << 32 - BITS) - 2, FACES = 1 << BITS - 2;
    public static final String UNIFORM = "AntimatterSections";
    private static final String SWITCH = "ANTIMATTER_DIRECT";
    /** The land's uniforms and the places of the sections. */
    public static final BindGroupLayout LAYOUT = BindGroupLayout.builder().withUniform("TerrainUniform", UniformType.UNIFORM_BUFFER)
            .withUniform("TerrainVertexBuffer", UniformType.TEXEL_BUFFER, BindGroupLayouts.TERRAIN_VERTEX_TEXEL_FORMAT)
            .withUniform(UNIFORM, UniformType.TEXEL_BUFFER, GpuFormat.RGBA32_SINT).build();
    /** The same, with the land itself and the places read as uniform blocks. */
    private static final BindGroupLayout BLOCKS = BindGroupLayout.builder().withUniform("TerrainUniform", UniformType.UNIFORM_BUFFER)
            .withUniform("TerrainVertexBuffer", UniformType.UNIFORM_BUFFER).withUniform(UNIFORM, UniformType.UNIFORM_BUFFER).build();
    private static volatile String why = "not used";
    private static volatile boolean shader;
    private static long calls, draws;

    private Direct() {
    }

    /** Whether the land's shader is to be made for it. Asked once while the shaders load, by whatever thread loads them. */
    static boolean wanted() {
        Machine.probe();
        if (!Feature.DIRECT_SOLIDS.on()) return false;
        if (RenderSystem.getDevice().getDeviceInfo().features().multiDrawDirectInterleaved()) return true;
        why = "the graphics driver has no direct lists";
        return false;
    }

    /** What land's memory is used for ({@code GpuBuffer.USAGE_}): the game's answer, and uniform blocks where they are read. */
    public static int use(int usage) {
        return usage;
    }

    /** The land's vertex shader: for our own pipelines it looks the section up, for the game's it stays as it is. */
    static String shader(String text) {
        shader = false;
        return wanted() ? able(text) : text;
    }

    private static final String LAND = "uniform usamplerBuffer TerrainVertexBuffer;\n";

    static String able(String text) {
        String inputs = "#ifdef MULTIDRAW_TERRAIN\nlayout(location = 0) in ivec3 ChunkPosition;\nlayout(location = 1) in float ChunkVisibility;\nlayout(location = 2) in ivec2 BufferStartOffsets;\n#endif\n";
        if (Shaders.count(text, inputs) != 1 || Shaders.count(text, "void main() {\n") != 1 || Shaders.count(text, "gl_VertexIndex);") != 1
                || Shaders.count(text, LAND) != 1 || Shaders.count(text, "decodeVertex(usamplerBuffer vertexBuffer, ") != 1 || Shaders.count(text, "decodeVertex(TerrainVertexBuffer, ") != 1) {
            why = "off: the land's shader is not the known one (a resource pack?)";
            Log.warn("Direct terrain draws: terrain.vsh is not the known text, so land is drawn the game's way");
            return text;
        }
        shader = true;
        why = "on";
        return text.replace("gl_VertexIndex);", "ANTIMATTER_VERTEX);").replace(inputs, """
                #ifdef ANTIMATTER_DIRECT
                #define ANTIMATTER_VERTEX (gl_VertexIndex & ((1 << BITS) - 1))
                #ifdef ANTIMATTER_LAND_BLOCK
                layout(std140) uniform AntimatterSections { ivec4 antimatterPlaces[1048576]; };
                #define ANTIMATTER_PLACE(at) antimatterPlaces[at]
                #else
                uniform isamplerBuffer AntimatterSections;
                #define ANTIMATTER_PLACE(at) texelFetch(AntimatterSections, at)
                #endif
                ivec3 ChunkPosition;
                float ChunkVisibility;
                ivec2 BufferStartOffsets;
                #else
                #define ANTIMATTER_VERTEX gl_VertexIndex
                """.replace("BITS", "" + BITS) + inputs + "#endif\n").replace(LAND, """
                #ifdef ANTIMATTER_LAND_BLOCK
                layout(std140) uniform TerrainVertexBuffer { uvec4 antimatterLand[4194304]; };
                #define ANTIMATTER_LAND_TAKEN
                #define ANTIMATTER_LAND_GIVEN
                #define texelFetch(from, at) antimatterLand[at]
                #else
                uniform usamplerBuffer TerrainVertexBuffer;
                #define ANTIMATTER_LAND_TAKEN usamplerBuffer vertexBuffer,
                #define ANTIMATTER_LAND_GIVEN TerrainVertexBuffer,
                #endif
                """).replace("decodeVertex(usamplerBuffer vertexBuffer, ", "decodeVertex(ANTIMATTER_LAND_TAKEN ").replace("decodeVertex(TerrainVertexBuffer, ", "decodeVertex(ANTIMATTER_LAND_GIVEN ").replace("void main() {\n", "void main() {\n" + """
                #ifdef ANTIMATTER_DIRECT
                    int antimatterPlace = (int(uint(gl_VertexIndex) >> BITSu) + gl_InstanceIndex * WINDOW) * 2;
                    ivec4 antimatterFirst = ANTIMATTER_PLACE(antimatterPlace - 2);
                    ChunkPosition = antimatterFirst.xyz;
                    ChunkVisibility = intBitsToFloat(antimatterFirst.w);
                    BufferStartOffsets = ANTIMATTER_PLACE(antimatterPlace - 1).xy;
                #endif
                """.replace("BITS", "" + BITS).replace("WINDOW", "" + WINDOW));
    }

    private static final Map<RenderPipeline, RenderPipeline> OURS = new IdentityHashMap<>();

    /** The pipeline for our lists in place of the game's for its own: other inputs, everything else the same. */
    public static synchronized RenderPipeline ours(RenderPipeline p) {
        Map<RenderPipeline, RenderPipeline> made = OURS;
        RenderPipeline q = made.get(p);
        if (q != null) return q;
        Set<String> flags = new HashSet<>(p.getShaderDefines().flags());
        flags.add(SWITCH);
        List<BindGroupLayout> layouts = p.getBindGroupLayouts().stream().map(l -> l == BindGroupLayouts.TERRAIN_INFO ? LAYOUT : l).toList();
        q = new RenderPipeline(p.getLocation().withSuffix("_antimatter_direct"), p.getShaders(), new ShaderDefines(p.getShaderDefines().values(), flags), layouts,
                p.getColorTargetStates().toArray(new ColorTargetState[0]), p.getDepthStencilState(), p.getPolygonMode(), p.isCull(), new VertexFormat[0], p.getPrimitiveTopology(), p.pushConstantSize());
        made.put(p, q);
        return q;
    }

    /** While loading: our pipelines are made instead of the ones they stand in for. */
    public static Stream<PipelineCache.Key> prepare(Stream<PipelineCache.Key> all) {
        if (!Feature.TERRAIN.on() || !ready()) return all;
        return all.map(k -> k.pipeline().getVertexFormatBindings().contains(DefaultVertexFormat.CHUNK_DATA_INSTANCED) ? new PipelineCache.Key(ours(k.pipeline()), k.subpass()) : k);
    }

    /** Not while a shader pack draws the world: its programs do not look places up. */
    static boolean ready() {
        return shader && Feature.DIRECT_SOLIDS.on() && !ShaderBridge.packActive();
    }

    /** One group of draws: first index, count and vertex offset each, all with places of one window. */
    static void draw(RenderPass pass, GpuBuffer places, long list, int count, int window) {
        pass.setUniform(UNIFORM, places);
        int most = RenderSystem.getDevice().getDeviceInfo().limits().maxMultiDrawDirectInterleavedDrawCount();
        for (int at = 0; at < count; at += most) {
            int n = Math.min(most, count - at);
            pass.multiDrawIndexed(MemoryUtil.memIntBuffer(list + at * 12L, n * 3), 1, window, n);
        }
        calls++;
        draws += count;
    }

    public static String stats() {
        return String.format(Locale.ROOT, "Direct terrain draws: %s; %d draws in %d lists", Feature.DIRECT_SOLIDS.on() ? why : "off", draws, calls);
    }
}
