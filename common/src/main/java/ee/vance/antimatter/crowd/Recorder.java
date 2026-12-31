package ee.vance.antimatter.crowd;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;

import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Takes the place of Minecraft's buffer source while one core draws its share of the entities: the same runs in the
 * same order, but kept instead of drawn. One shared run is open at a time, like in vanilla; the fixed types vanilla
 * keeps open next to it (enchantment glint and the like) have a buffer of their own here too.
 */
final class Recorder implements MultiBufferSource {
    private static final class Fixed {
        final RenderType type;
        final ByteBufferBuilder bytes = new ByteBufferBuilder(4096);
        BufferBuilder open;
        int item;

        Fixed(RenderType type) {
            this.type = type;
        }
    }

    private final ByteBufferBuilder shared = new ByteBufferBuilder(1 << 18);
    private final Map<RenderType, Fixed> fixed = new IdentityHashMap<>();
    private Fixed[] opened = new Fixed[8];
    private int openedCount;
    private RenderType type;
    private BufferBuilder open;
    /** The item vertices are written for now (a shader pack asks for it), the one of the open run, and of each run. */
    private int item;
    private final int[] outer = new int[16];
    private int within;
    private int openItem;
    int[] items = new int[512];

    RenderType[] types = new RenderType[512];
    MeshData[] meshes = new MeshData[512];
    boolean[] isFixed = new boolean[512];
    int runs;

    Recorder(Iterable<RenderType> fixedTypes) {
        for (RenderType t : fixedTypes) fixed.put(t, new Fixed(t));
    }

    @Override
    public VertexConsumer getBuffer(RenderType t) {
        if (t == type && open != null && item == openItem) {
            if (t.canConsolidateConsecutiveGeometry()) return open;
            endRun();
        }
        Fixed f = fixed.get(t);
        if (f != null) {
            if (f.open != null && (!t.canConsolidateConsecutiveGeometry() || f.item != item)) {
                add(t, f.open.build(), true, f.item);
                f.open = null;
            } else if (f.open != null) {
                return f.open;
            }
            if (openedCount == opened.length) opened = Arrays.copyOf(opened, openedCount * 2);
            opened[openedCount++] = f;
            f.item = item;
            return f.open = new BufferBuilder(f.bytes, t.mode(), t.format());
        }
        endRun();
        type = t;
        openItem = item;
        return open = new BufferBuilder(shared, t.mode(), t.format());
    }

    private void endRun() {
        if (open == null) return;
        BufferBuilder b = open;
        open = null;
        add(type, b.build(), false, openItem);
        type = null;
    }

    private void add(RenderType t, MeshData m, boolean fixedType, int item) {
        if (m == null) return;
        if (runs == types.length) {
            types = Arrays.copyOf(types, runs * 2);
            meshes = Arrays.copyOf(meshes, runs * 2);
            isFixed = Arrays.copyOf(isFixed, runs * 2);
            items = Arrays.copyOf(items, runs * 2);
        }
        types[runs] = t;
        isFixed[runs] = fixedType;
        items[runs] = item;
        meshes[runs++] = m;
    }

    /** One entity is complete: nothing of it stays open. */
    void endEntity() {
        endRun();
        for (int i = 0; i < openedCount; i++) {
            Fixed f = opened[i];
            opened[i] = null;
            if (f.open != null) add(f.type, f.open.build(), true, f.item);
            f.open = null;
        }
        openedCount = 0;
        item = 0;
        within = 0;
    }

    void itemBegins(int id) {
        if (within < outer.length) outer[within] = item;
        within++;
        item = id;
    }

    void itemEnds() {
        if (within > 0 && --within < outer.length) item = outer[within];
    }

    /** Drops an entity that could not be finished here. */
    void rollBack(int from) {
        try {
            endEntity();
        } catch (IllegalStateException halfVertex) {
            open = null;
            type = null;
            for (int i = 0; i < openedCount; i++) opened[i].open = null;
            openedCount = 0;
        }
        for (int i = from; i < runs; i++) {
            meshes[i].close();
            meshes[i] = null;
            types[i] = null;
        }
        runs = from;
    }

    /** After the frame's draws: all memory is free for the next frame. */
    void reset() {
        for (int i = 0; i < runs; i++) {
            if (meshes[i] != null) meshes[i].close();
            meshes[i] = null;
            types[i] = null;
        }
        runs = 0;
        shared.clear();
        for (Fixed f : fixed.values()) f.bytes.clear();
    }
}
