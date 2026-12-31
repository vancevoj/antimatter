package ee.vance.antimatter.replay;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexConsumer;
import ee.vance.antimatter.mixin.replay.BufferBuilderAccess;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenHashMap;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.IdentityHashMap;

/**
 * The buffer source a renderer writes into during a capture. Each render type gets a real vanilla
 * {@link BufferBuilder} over a private buffer, so every mod's BufferBuilder mixins (Sodium's writers, Iris's
 * extended formats) behave exactly as in the real pass. Extends {@link MultiBufferSource.BufferSource} so renderers
 * that cast and flush still work; a flush is recorded as a taint.
 */
final class Recorder extends MultiBufferSource.BufferSource {
    private static final class Slot {
        final TypeInfo info;
        ByteBufferBuilder bytes;
        BufferBuilder builder;
        MeshData mesh;
        int index;

        Slot(TypeInfo info) {
            this.info = info;
        }
    }

    private final IdentityHashMap<RenderType, Slot> slots = new IdentityHashMap<>();
    private final ArrayList<Slot> used = new ArrayList<>();
    private final IntArrayList segSlot = new IntArrayList();
    private final IntArrayList segStart = new IntArrayList();
    private RenderType last;
    long lastHash;
    private static int buildErrors;

    Recorder() {
        super(new ByteBufferBuilder(64), new Object2ObjectLinkedOpenHashMap<>());
    }

    void begin() {
        used.clear();
        segSlot.clear();
        segStart.clear();
        last = null;
    }

    @Override
    public VertexConsumer getBuffer(RenderType type) {
        Slot s = slots.get(type);
        if (s == null) {
            s = new Slot(TypeInfo.of(type));
            slots.put(type, s);
        }
        if (!s.info.replayable) {
            Taint.mark(Taint.UNSUPPORTED);
        }
        if (s.builder == null) {
            if (s.bytes == null) {
                s.bytes = new ByteBufferBuilder(4096);
                ((RecorderMark) s.bytes).antimatter$setRecorder(true);
            }
            s.builder = new BufferBuilder(s.bytes, type.mode(), type.format());
            s.index = used.size();
            used.add(s);
        }
        if (type != last) {
            segSlot.add(s.index);
            segStart.add(((BufferBuilderAccess) s.builder).antimatter$vertices());
            last = type;
        }
        return s.builder;
    }

    @Override
    public void endBatch() {
        Taint.mark(Taint.FLUSH);
    }

    @Override
    public void endLastBatch() {
        Taint.mark(Taint.FLUSH);
    }

    @Override
    public void endBatch(RenderType type) {
        Taint.mark(Taint.FLUSH);
    }

    /**
     * Ends the capture. Returns the stream when {@code keep}, else null; the hash is always in {@link #lastHash}.
     * Returns null and sets the ERROR taint when a builder was left in a broken state.
     */
    Stream finish(boolean keep) {
        int n = used.size();
        try {
            for (Slot s : used) {
                s.mesh = s.builder.build();
                s.builder = null;
            }
        } catch (Throwable t) {
            Taint.mark(Taint.ERROR);
            if (buildErrors++ < 5) {
                ee.vance.antimatter.core.Log.warn("Replay: recorded buffer left incomplete: " + t);
            }
            discardAll();
            return null;
        }
        try {
            int[] counts = new int[n];
            int[] offsets = new int[n];
            int total = 0;
            long h = 0x243F6A8885A308D3L;
            for (int i = 0; i < n; i++) {
                Slot s = used.get(i);
                counts[i] = s.mesh == null ? 0 : s.mesh.drawState().vertexCount();
                offsets[i] = total;
                total += counts[i] * s.info.stride;
                h = Stream.mix(h, s.info.id);
                h = Stream.mix(h, counts[i]);
                if (s.mesh != null) {
                    ByteBuffer vb = s.mesh.vertexBuffer();
                    h = Stream.hashBytes(h, MemoryUtil.memAddress(vb), vb.remaining());
                }
            }
            int segs = segSlot.size();
            int[] st = new int[segs];
            int[] ss = new int[segs];
            int[] se = new int[segs];
            for (int i = 0; i < segs; i++) {
                st[i] = segSlot.getInt(i);
                ss[i] = segStart.getInt(i);
                int end = counts[st[i]];
                for (int j = i + 1; j < segs; j++) {
                    if (segSlot.getInt(j) == st[i]) {
                        end = segStart.getInt(j);
                        break;
                    }
                }
                se[i] = end;
                h = Stream.mix(h, st[i]);
                h = Stream.mix(h, ss[i]);
            }
            lastHash = h;
            if (!keep) {
                return null;
            }
            ByteBuffer data = ByteBuffer.allocateDirect(total);
            long dst = total == 0 ? 0 : MemoryUtil.memAddress(data);
            TypeInfo[] types = new TypeInfo[n];
            for (int i = 0; i < n; i++) {
                Slot s = used.get(i);
                types[i] = s.info;
                if (s.mesh != null) {
                    ByteBuffer vb = s.mesh.vertexBuffer();
                    MemoryUtil.memCopy(MemoryUtil.memAddress(vb), dst + offsets[i], vb.remaining());
                }
            }
            return new Stream(types, counts, offsets, data, st, ss, se, h);
        } finally {
            for (Slot s : used) {
                if (s.mesh != null) {
                    s.mesh.close();
                    s.mesh = null;
                }
            }
        }
    }

    private void discardAll() {
        for (Slot s : used) {
            s.builder = null;
            if (s.mesh != null) {
                try {
                    s.mesh.close();
                } catch (Throwable ignored) {
                }
                s.mesh = null;
            }
            if (s.bytes != null) {
                s.bytes.close();
                s.bytes = null;
            }
        }
        used.clear();
    }

    void close() {
        discardAll();
        for (Slot s : slots.values()) {
            if (s.bytes != null) {
                s.bytes.close();
                s.bytes = null;
            }
        }
        slots.clear();
    }
}
