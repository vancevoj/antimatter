package rip.antimatter.modern;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass.Draw;
import com.mojang.renderpearl.api.pipeline.IndexType;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Objects;
import net.minecraft.client.renderer.DynamicGpuData;
import net.minecraft.client.renderer.DynamicGpuData.ChunkSectionInfo;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import org.lwjgl.system.MemoryUtil;

/** Reuse the CPU draw list with the game's 26.3 pipelines when indirect draws are unavailable. */
final class PlainDraws {
    private static EnumMap<ChunkSectionLayer, List<Draw<GpuBufferSlice[]>>> layers;
    private static ChunkSectionInfo[] info;

    private PlainDraws() {}

    static void clear() {
        info = null;
        layers = null;
    }

    /** One std140 ivec3 and a float. Check the row before any raw memory access. */
    static long address(long base, int row, long capacity) {
        if (base == 0 || DynamicGpuData.CHUNK_SECTION_UBO_SIZE != 16)
            throw new IllegalStateException("Missing or incompatible section data");
        return base + Objects.checkIndex((long) row, capacity) * DynamicGpuData.CHUNK_SECTION_UBO_SIZE;
    }

    static ChunkSectionInfo read(long base, int row, long capacity) {
        long p = address(base, row, capacity);
        return new ChunkSectionInfo(MemoryUtil.memGetInt(p), MemoryUtil.memGetInt(p + 4),
                MemoryUtil.memGetInt(p + 8), MemoryUtil.memGetFloat(p + 12));
    }

    static void list(ChunkSectionLayer[] kinds, List<GpuBuffer> heaps, List<SectionDraws.Group> groups,
                     int total, long places, long capacity) {
        var next = new EnumMap<ChunkSectionLayer, List<Draw<GpuBufferSlice[]>>>(ChunkSectionLayer.class);
        for (var layer : kinds) next.put(layer, new ArrayList<>());
        var data = new ChunkSectionInfo[total];
        int at = 0;
        for (SectionDraws.Group group : groups) {
            if (group.count == 0) continue;
            var out = next.get(kinds[group.layer]);
            var vertices = heaps.get(group.heap);
            var index = group.index < 0 ? null : heaps.get(group.index);
            var type = group.index < 0 ? null : IndexType.values()[group.type];
            int[] word = group.c;
            for (int i = 0; i < group.count * 5; i += 5) {
                int slot = at++;
                data[slot] = read(places, word[i + 4], capacity);
                out.add(new Draw<>(0, vertices, index, type, word[i + 2], word[i], word[i + 3],
                        (slices, pass) -> pass.setUniform("ChunkSection", slices[slot])));
            }
        }
        layers = next;
        info = data;
    }

    static ChunkSectionsToRender frame(GpuBufferSlice transform, int largest) {
        var uniforms = RenderSystem.getDynamicUniforms().writeChunkSections(info);
        return new ChunkSectionsToRender.DrawSeparate(transform, layers, largest, uniforms);
    }
}
