package ee.vance.antimatter.light;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.mixin.lightremesh.DataLayerAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.lighting.LevelLightEngine;

/**
 * Server light data on the client (light update packets, chunk packets) marks every received section and its 26
 * neighbours for a remesh, whatever changed. In singleplayer that data is mostly what the client light engine already
 * computed for the same block change, so a light change that the client handled with a handful of remeshes is
 * followed by a 5x5x5 block of remeshes per changed area.
 *
 * <p>A section's mesh reads light only inside its own 16x16x16 blocks and the one-block shell around them (smooth
 * lighting and ambient occlusion look one block out). That is the rule vanilla's own client light engine uses to mark
 * sections after it changes a value ({@code SectionPos.aroundAndAtBlockPos} in
 * {@code LayerLightSectionStorage.setStoredLevel}). Here the received section is compared with the data the client
 * has for it: equal data queues nothing and marks nothing (the values the renderer reads stay the same); different
 * data is queued as vanilla does and marks exactly the sections whose 18x18x18 box holds a changed value. With no
 * client data to compare against (a new section) everything stays vanilla. Light values are never changed.
 */
public final class LightRemesh {
    /** The next dirty call of readSectionList belongs to a section whose data was equal: mark nothing. */
    private static boolean skipNext;
    /** The next dirty call marks the neighbours flagged here (index (dx+1)*9 + (dy+1)*3 + dz+1). */
    private static boolean preciseNext;
    private static final boolean[] MARK = new boolean[27];

    private LightRemesh() {
    }

    /** Before readSectionList queues a received section. False: skip the queue (equal data). */
    public static boolean beforeQueue(LevelLightEngine engine, LightLayer layer, SectionPos pos, DataLayer incoming) {
        skipNext = false;
        preciseNext = false;
        try {
            LightStats.packetSections++;
            DataLayer cur = engine.getLayerListener(layer).getDataLayerData(pos);
            if (cur == null || incoming == null) {
                return true;
            }
            java.util.Arrays.fill(MARK, false);
            if (!markChanges(cur, incoming)) {
                LightStats.packetSectionsSame++;
                skipNext = true;
                return false;
            }
            preciseNext = true;
            return true;
        } catch (Throwable t) {
            Guard.fail(Feature.LIGHT_REMESH, t);
            skipNext = false;
            preciseNext = false;
            return true;
        }
    }

    /** Instead of setSectionDirtyWithNeighbors in readSectionList. False: let vanilla mark all 27. */
    public static boolean markDirty(int x, int y, int z) {
        LightStats.packetMarksVanilla += 27;
        if (skipNext) {
            skipNext = false;
            return true;
        }
        if (!preciseNext) {
            LightStats.packetMarksOurs += 27;
            return false;
        }
        preciseNext = false;
        var renderer = Minecraft.getInstance().levelExtractor;
        for (int i = 0; i < 27; i++) {
            if (MARK[i]) {
                renderer.setSectionDirty(x + i / 9 - 1, y + (i / 3) % 3 - 1, z + i % 3 - 1);
                LightStats.packetMarksOurs++;
            }
        }
        return true;
    }

    private static int nibble(byte[] data, int fill, int index) {
        if (data == null) {
            return fill;
        }
        return (data[index >> 1] >> ((index & 1) << 2)) & 15;
    }

    private static boolean markChanges(DataLayer a, DataLayer b) {
        return markChanges(((DataLayerAccess) a).antimatter$data(), ((DataLayerAccess) a).antimatter$defaultValue(),
                ((DataLayerAccess) b).antimatter$data(), ((DataLayerAccess) b).antimatter$defaultValue(), MARK);
    }

    /** Packet and engine callers only need the set of affected sections. */
    static boolean markChanges(byte[] da, int fa, byte[] db, int fb, boolean[] mark) {
        if (Feature.LIGHT_ROW_DIFF.on()) {
            try {
                int mask = LightRows.mask(da, fa, db, fb);
                for (int bits = mask; bits != 0; bits &= bits - 1) {
                    mark[Integer.numberOfTrailingZeros(bits)] = true;
                }
                return mask != 0;
            } catch (Throwable t) {
                Guard.fail(Feature.LIGHT_ROW_DIFF, t);
            }
        }
        return diff(da, fa, db, fb, mark) != 0;
    }

    /** Number of differing light values (null data = every value is the fill value), with flags for affected meshes. */
    static int diff(byte[] da, int fa, byte[] db, int fb, boolean[] mark) {
        if (da == null && db == null) {
            if (fa == fb) {
                return 0;
            }
            java.util.Arrays.fill(mark, true);
            return 4096;
        }
        if (da != null && db != null && java.util.Arrays.equals(da, db)) {
            return 0;
        }
        int changed = 0;
        for (int bi = 0; bi < 2048; bi++) {
            if (da != null && db != null && da[bi] == db[bi]) {
                continue;
            }
            for (int half = 0; half < 2; half++) {
                int index = (bi << 1) | half;
                if (nibble(da, fa, index) != nibble(db, fb, index)) {
                    changed++;
                    flag(mark, index & 15, index >> 8, (index >> 4) & 15);
                }
            }
        }
        return changed;
    }

    /** Same neighbourhood as vanilla's SectionPos.aroundAndAtBlockPos for a position inside the section. */
    private static void flag(boolean[] mark, int x, int y, int z) {
        int x0 = x == 0 ? -1 : 0;
        int x1 = x == 15 ? 1 : 0;
        int y0 = y == 0 ? -1 : 0;
        int y1 = y == 15 ? 1 : 0;
        int z0 = z == 0 ? -1 : 0;
        int z1 = z == 15 ? 1 : 0;
        for (int dx = x0; dx <= x1; dx++) {
            for (int dy = y0; dy <= y1; dy++) {
                for (int dz = z0; dz <= z1; dz++) {
                    mark[(dx + 1) * 9 + (dy + 1) * 3 + dz + 1] = true;
                }
            }
        }
    }
}
