package net.minecraft.client.renderer;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexConsumer;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Antimatter's own buffer source in place of 1.20.1's, with the outline of later versions: a render type with memory of
 * its own no longer ends the run of the shared type before it, so a crowd takes fewer draws. The order things are drawn
 * in stays the game's: shared types in the order they come, types with their own memory when they are asked for.
 */
public interface MultiBufferSource {
    static BufferSource immediate(BufferBuilder shared) { return new BufferSource(shared, Map.of()); }

    static BufferSource immediateWithBuffers(Map<RenderType, BufferBuilder> own, BufferBuilder shared) { return new BufferSource(shared, own); }

    static BufferSource immediate(ByteBufferBuilder shared) { return new BufferSource(shared, new LinkedHashMap<>()); }

    static BufferSource immediateWithBuffers(Map<RenderType, ByteBufferBuilder> own, ByteBufferBuilder shared) { return new BufferSource(shared, own); }

    VertexConsumer getBuffer(RenderType type);

    class BufferSource implements MultiBufferSource {
        protected final ByteBufferBuilder sharedBuffer;
        protected final Map<RenderType, ByteBufferBuilder> fixedBuffers;
        protected final Map<RenderType, BufferBuilder> startedBuilders = new HashMap<>();
        protected RenderType lastSharedType;

        protected BufferSource(BufferBuilder shared, Map<RenderType, BufferBuilder> own) {
            this(shared.memory(), memory(own));
        }

        protected BufferSource(ByteBufferBuilder shared, Map<RenderType, ByteBufferBuilder> own) {
            sharedBuffer = shared;
            fixedBuffers = own;
        }

        private static Map<RenderType, ByteBufferBuilder> memory(Map<RenderType, BufferBuilder> own) {
            Map<RenderType, ByteBufferBuilder> m = new LinkedHashMap<>();
            own.forEach((t, b) -> m.put(t, b.memory()));
            return m;
        }

        @Override
        public VertexConsumer getBuffer(RenderType type) {
            BufferBuilder open = startedBuilders.get(type);
            if (open != null) {
                if (type.canConsolidateConsecutiveGeometry()) return open;
                endBatch(type);
            }
            ByteBufferBuilder memory = fixedBuffers.get(type);
            if (memory == null) {
                endLastBatch();
                memory = sharedBuffer;
                lastSharedType = type;
            }
            open = new BufferBuilder(memory, type.mode(), type.format());
            startedBuilders.put(type, open);
            return open;
        }

        public void endLastBatch() {
            RenderType last = lastSharedType;
            if (last == null) return;
            endBatch(last);
            lastSharedType = null;
        }

        public void endBatch() {
            endLastBatch();
            for (RenderType t : fixedBuffers.keySet()) endBatch(t);
        }

        public void endBatch(RenderType type) {
            BufferBuilder b = startedBuilders.remove(type);
            if (b != null) endBatch(type, b);
        }

        private void endBatch(RenderType type, BufferBuilder written) {
            MeshData mesh = written.build();
            if (mesh != null) {
                if (type.sortOnUpload()) mesh.sortForUpload(fixedBuffers.getOrDefault(type, sharedBuffer), RenderSystem.getVertexSorting());
                type.draw(mesh);
            }
            if (type.equals(lastSharedType)) lastSharedType = null;
        }
    }
}
