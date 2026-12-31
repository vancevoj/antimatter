package ee.vance.antimatter.join;

import com.google.common.collect.ImmutableList;
import com.mojang.blaze3d.vertex.VertexBuffer;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.ForeignPatches;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.terrain.TerrainBuffer;
import ee.vance.antimatter.terrain.TerrainSection;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/** Scope deferred layer creation to sections built by the view area on the client thread. */
public final class SectionBuffers {
    public interface Slot {
        LayerMap<RenderType, VertexBuffer> antimatter$layers();
    }

    private static final ThreadLocal<SectionBuffers> VIEW = new ThreadLocal<>();
    private final LayerMap.Counts counts = new LayerMap.Counts();
    private final List<RenderType> layers = List.copyOf(RenderType.chunkBufferLayers());

    private SectionBuffers() {
    }

    public static SectionBuffers begin() {
        if (!Feature.JOIN_SECTION_BUFFERS.on()) {
            return null;
        }
        try {
            if (!(RenderType.chunkBufferLayers() instanceof ImmutableList<?>)) {
                Guard.disable(Feature.JOIN_SECTION_BUFFERS, "the chunk layer list can change");
                return null;
            }
            String section = "net.minecraft.client.renderer.chunk.SectionRenderDispatcher$RenderSection";
            String hit = ForeignPatches.text(ForeignPatches.hits(section, Set.of("getBuffer", "createCompileTask",
                    "releaseBuffers", "lambda$new$1")));
            if (hit != null || VIEW.get() != null) {
                Guard.disable(Feature.JOIN_SECTION_BUFFERS, "changed section buffer lifecycle: " + hit);
                return null;
            }
            SectionBuffers view = new SectionBuffers();
            VIEW.set(view);
            return view;
        } catch (Throwable t) {
            Guard.fail(Feature.JOIN_SECTION_BUFFERS, t);
            return null;
        }
    }

    public static SectionBuffers current() {
        return Feature.JOIN_SECTION_BUFFERS.on() ? VIEW.get() : null;
    }

    public void end() {
        VIEW.remove();
    }

    public LayerMap<RenderType, VertexBuffer> reserve(RenderSection section, Supplier<Map<RenderType, VertexBuffer>> factory) {
        return new LayerMap<>(counts, () -> {
            Map<RenderType, VertexBuffer> map = factory.get();
            boolean intact = map.size() == layers.size();
            for (int i = 0; i < layers.size(); i++) {
                VertexBuffer value = map.get(layers.get(i));
                if (value == null || value.isInvalid()) {
                    intact = false;
                }
                if (section instanceof TerrainSection && value instanceof TerrainBuffer buffer) {
                    buffer.antimatter$own(section, i);
                }
            }
            if (!intact) {
                Guard.disable(Feature.JOIN_SECTION_BUFFERS, "a section constructor returned unexpected layers");
            }
            return map;
        }, SectionBuffers::unexpectedCaller, VertexBuffer::close);
    }

    private static CompletableFuture<Void> unexpectedCaller(Runnable action) {
        Guard.disable(Feature.JOIN_SECTION_BUFFERS, "a worker requested a section before task preparation");
        return Minecraft.getInstance().submit(action);
    }

    /** Check each section's reservation before publishing the view to workers. */
    public void verify(RenderSection[] sections) {
        if (sections == null) {
            Guard.disable(Feature.JOIN_SECTION_BUFFERS, "no section array to verify");
            return;
        }
        int intact = 0;
        for (RenderSection section : sections) {
            LayerMap<?, ?> map = section instanceof Slot slot ? slot.antimatter$layers() : null;
            if (map != null && map.belongsTo(counts)) {
                intact++;
            }
        }
        if (!Feature.JOIN_SECTION_BUFFERS.on() || sections.length != intact || intact != counts.reserved) {
            Guard.disable(Feature.JOIN_SECTION_BUFFERS, "expected " + sections.length + " section maps, found " + intact);
            for (RenderSection section : sections) {
                if (section instanceof Slot slot && slot.antimatter$layers() != null) {
                    slot.antimatter$layers().prepare();
                }
            }
        } else {
            Log.info("Section buffers: verified " + intact + " sections with " + layers.size() + " slots each");
        }
    }

    public void released() {
        Log.info("Section buffers: " + counts.reserved + " sections, " + counts.activated + " used, "
                + counts.discarded + " closed unused, " + (counts.discarded * layers.size()) + " buffers avoided");
        if (counts.reserved != counts.activated + counts.discarded) {
            Guard.disable(Feature.JOIN_SECTION_BUFFERS, "incomplete release count");
        }
    }
}
