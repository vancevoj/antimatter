package ee.vance.antimatter.replay;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import org.lwjgl.system.MemoryUtil;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;

/**
 * Static block entities of one 16x16x16 chunk section, batched per order-independent render type into one GPU
 * buffer each, in section-local coordinates. Members stay in the buffer when they go stale; they are simply not
 * drawn (their slot is never requested) until the next rebuild drops them.
 */
final class Section {
    static final class Batch {
        final TypeInfo type;
        final VertexBuffer vb;
        final int[] first;
        final int[] count;
        final int vertices;

        Batch(TypeInfo type, VertexBuffer vb, int[] first, int[] count, int vertices) {
            this.type = type;
            this.vb = vb;
            this.first = first;
            this.count = count;
            this.vertices = vertices;
        }
    }

    final long key;
    final int ox;
    final int oy;
    final int oz;
    final ReferenceOpenHashSet<Entry> members = new ReferenceOpenHashSet<>();
    Entry[] slots = new Entry[0];
    long[] slotHash = new long[0];
    Batch[] batches = new Batch[0];
    long[] req = new long[0];
    long touchedFrame = -1;
    boolean dirty;
    int dead;
    long gpuBytes;
    Object skyRef;
    Object blockRef;
    private long lightFrame = -1;

    Section(long key) {
        this.key = key;
        this.ox = SectionPos.sectionToBlockCoord(SectionPos.x(key));
        this.oy = SectionPos.sectionToBlockCoord(SectionPos.y(key));
        this.oz = SectionPos.sectionToBlockCoord(SectionPos.z(key));
    }

    /** This frame's sky and block light data layers of the section (identity changes whenever light changes). */
    void refreshLight(net.minecraft.world.level.Level level, long frame) {
        if (lightFrame == frame) {
            return;
        }
        lightFrame = frame;
        SectionPos sp = SectionPos.of(key);
        var engine = level.getLightEngine();
        skyRef = engine.getLayerListener(net.minecraft.world.level.LightLayer.SKY).getDataLayerData(sp);
        blockRef = engine.getLayerListener(net.minecraft.world.level.LightLayer.BLOCK).getDataLayerData(sp);
    }

    void request(int slot) {
        req[slot >> 6] |= 1L << slot;
    }

    void clearRequests() {
        Arrays.fill(req, 0L);
    }

    /** Rebuilds the GPU buffers from the members that are cached now. Render thread, GL. Returns bytes uploaded. */
    long rebuild() {
        dirty = false;
        dead = 0;
        ArrayList<Entry> live = new ArrayList<>();
        for (Entry e : members) {
            if (e.state == Entry.CACHED && e.stream != null && e.stream.anyT2) {
                live.add(e);
            }
        }
        live.sort((a, b) -> Long.compare(a.pos, b.pos));
        freeBatches();
        int n = live.size();
        slots = live.toArray(new Entry[0]);
        slotHash = new long[n];
        req = new long[(n + 63) >> 6];
        IdentityHashMap<TypeInfo, int[]> totals = new IdentityHashMap<>();
        ArrayList<TypeInfo> order = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            Entry e = slots[i];
            e.slot = i;
            slotHash[i] = e.stream.hash;
            Stream s = e.stream;
            for (int t = 0; t < s.types.length; t++) {
                if (s.t2[t] && s.counts[t] > 0) {
                    int[] tot = totals.get(s.types[t]);
                    if (tot == null) {
                        tot = new int[1];
                        totals.put(s.types[t], tot);
                        order.add(s.types[t]);
                    }
                    tot[0] += s.counts[t];
                }
            }
        }
        long uploaded = 0;
        ArrayList<Batch> out = new ArrayList<>();
        for (TypeInfo type : order) {
            int vertices = totals.get(type)[0];
            int stride = type.stride;
            int[] first = new int[n];
            int[] count = new int[n];
            try (ByteBufferBuilder bytes = new ByteBufferBuilder(vertices * stride)) {
                long base = bytes.reserve(vertices * stride);
                int v = 0;
                for (int i = 0; i < n; i++) {
                    Stream s = slots[i].stream;
                    int t = indexOf(s, type);
                    first[i] = v;
                    if (t < 0 || s.counts[t] == 0 || !s.t2[t]) {
                        continue;
                    }
                    int c = s.counts[t];
                    count[i] = c;
                    long src = s.address + s.offsets[t];
                    long dst = base + (long) v * stride;
                    MemoryUtil.memCopy(src, dst, (long) c * stride);
                    long p = slots[i].pos;
                    float dx = BlockPos.getX(p) - ox;
                    float dy = BlockPos.getY(p) - oy;
                    float dz = BlockPos.getZ(p) - oz;
                    for (int k = 0; k < c; k++) {
                        long a = dst + (long) k * stride;
                        MemoryUtil.memPutFloat(a, MemoryUtil.memGetFloat(a) + dx);
                        MemoryUtil.memPutFloat(a + 4, MemoryUtil.memGetFloat(a + 4) + dy);
                        MemoryUtil.memPutFloat(a + 8, MemoryUtil.memGetFloat(a + 8) + dz);
                    }
                    v += c;
                }
                ByteBufferBuilder.Result result = bytes.build();
                VertexFormat.Mode mode = type.type.mode();
                MeshData mesh = new MeshData(result, new MeshData.DrawState(type.type.format(), vertices, mode.indexCount(vertices), mode,
                        VertexFormat.IndexType.least(vertices)));
                VertexBuffer vb = new VertexBuffer(VertexBuffer.Usage.STATIC);
                vb.bind();
                vb.upload(mesh);
                VertexBuffer.unbind();
                out.add(new Batch(type, vb, first, count, vertices));
                uploaded += (long) vertices * stride;
            }
        }
        batches = out.toArray(new Batch[0]);
        gpuBytes = uploaded;
        return uploaded;
    }

    private static int indexOf(Stream s, TypeInfo t) {
        for (int i = 0; i < s.types.length; i++) {
            if (s.types[i] == t) {
                return i;
            }
        }
        return -1;
    }

    void freeBatches() {
        for (Batch b : batches) {
            b.vb.close();
        }
        batches = new Batch[0];
        gpuBytes = 0;
    }

    void free() {
        RenderSystem.assertOnRenderThread();
        freeBatches();
        for (Entry e : slots) {
            if (e.section == this) {
                e.slot = -1;
            }
        }
        slots = new Entry[0];
        slotHash = new long[0];
        req = new long[0];
        members.clear();
    }
}
