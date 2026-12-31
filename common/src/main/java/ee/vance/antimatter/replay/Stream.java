package ee.vance.antimatter.replay;

import ee.vance.antimatter.core.Config;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

/**
 * One block entity's recorded output in block-entity-local space: vertex bytes per render type, plus the order of
 * getBuffer calls (segments) so a CPU replay requests buffers in the same order as the renderer did.
 */
final class Stream {
    final TypeInfo[] types;
    final int[] counts;
    final int[] offsets;
    final ByteBuffer data;
    final long address;
    /** Per type: drawn from the section buffer (T2) instead of copied into the frame's buffer (T1). */
    final boolean[] t2;
    final int[] segType;
    final int[] segStart;
    final int[] segEnd;
    final long hash;
    final boolean anyT2;
    final boolean allT2;
    final int vertices;

    Stream(TypeInfo[] types, int[] counts, int[] offsets, ByteBuffer data, int[] segType, int[] segStart, int[] segEnd, long hash) {
        this.types = types;
        this.counts = counts;
        this.offsets = offsets;
        this.data = data;
        this.address = data.capacity() == 0 ? 0 : MemoryUtil.memAddress(data);
        this.segType = segType;
        this.segStart = segStart;
        this.segEnd = segEnd;
        this.hash = hash;
        boolean orderFree = true;
        for (int i = 0; i < types.length; i++) {
            if (counts[i] > 0 && !types[i].orderFree) {
                orderFree = false;
            }
        }
        // Non-fixed opaque types move to the fixed-sheet flush point only when nothing blended of this block entity
        // could have been drawn over them in between (a translucent dome over an opaque base keeps its order).
        boolean anyOpaque = Config.replayAnyOpaque == 1 && orderFree;
        this.t2 = new boolean[types.length];
        boolean any = false;
        boolean all = true;
        int v = 0;
        for (int i = 0; i < types.length; i++) {
            v += counts[i];
            t2[i] = types[i].orderFree && (types[i].exactOrder || anyOpaque);
            if (counts[i] == 0) {
                continue;
            }
            if (t2[i]) {
                any = true;
            } else {
                all = false;
            }
        }
        this.anyT2 = any;
        this.allT2 = all;
        this.vertices = v;
    }

    static long mix(long h, long v) {
        h ^= v * 0x9E3779B97F4A7C15L;
        return Long.rotateLeft(h, 29) * 0xBF58476D1CE4E5B9L;
    }

    static long hashBytes(long h, long address, int length) {
        int i = 0;
        for (; i + 8 <= length; i += 8) {
            h = mix(h, MemoryUtil.memGetLong(address + i));
        }
        for (; i + 4 <= length; i += 4) {
            h = mix(h, MemoryUtil.memGetInt(address + i));
        }
        for (; i < length; i++) {
            h = mix(h, MemoryUtil.memGetByte(address + i));
        }
        return h;
    }
}
