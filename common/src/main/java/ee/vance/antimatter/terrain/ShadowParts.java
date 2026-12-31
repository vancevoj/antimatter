package ee.vance.antimatter.terrain;

import java.util.Arrays;

/**
 * Index the current shadow list once per split. Each region keeps a chain of section indices per
 * part, in the original order. No mesh, page or draw state is cached here.
 */
final class ShadowParts {
    static final int MAX = 32;
    private int[] heads = new int[0];
    private int[] next = new int[0];
    private int split;

    void invalidate() {
        split = 0;
    }

    void prepare(int parts, Region[] regions, int count, int[] first, int[] end, SectionData[] sections, int size) {
        if (split == parts) return;
        int bins = count * parts;
        if (heads.length < bins) heads = new int[bins + (bins >> 1)];
        if (next.length < size) next = new int[size + (size >> 1)];
        Arrays.fill(heads, 0, bins, -1);
        for (int i = 0; i < count; i++) {
            Region r = regions[i];
            for (int k = end[i] - 1; k >= first[i]; k--) {
                int bin = i * parts + part(r, sections[k].slot, parts);
                next[k] = heads[bin];
                heads[bin] = k;
            }
        }
        split = parts;
    }

    static int part(Region r, int slot, int parts) {
        return Math.floorMod((r.originX(slot) >> 4) + 3 * (r.originZ(slot) >> 4) + 5 * (r.originY(slot) >> 4), parts);
    }

    int first(int region, int part) {
        return heads[region * split + part];
    }

    int next(int k) {
        return next[k];
    }
}
