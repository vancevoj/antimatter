package ee.vance.antimatter.light;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.ForeignPatches;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.mixin.lightcolumn.ClientLevelAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.world.level.lighting.LevelLightEngine;

import java.util.Set;

/**
 * One ascending list in ClientPacketListener. Queueing light or changing section status does not publish
 * a light map, build a mesh or clear a dirty flag between these marks. Every mark has playerChanged=false.
 * Keep the first call for each section, including when ClientLight is holding marks for the worker.
 */
public final class LightColumn {
    private static boolean checked;
    private final ClientLevel level;
    private final int x;
    private final int z;
    private int lastY;
    private final Marker marker;

    interface Marker {
        void dirty(int x, int y, int z);
    }

    private LightColumn(ClientLevel level, int x, int y, int z, Marker marker) {
        this.level = level;
        this.x = x;
        this.lastY = y;
        this.z = z;
        this.marker = marker;
    }

    /** The first neighbourhood goes through the original call, including for an isolated light update. */
    public static LightColumn begin(ClientLevel level, int x, int y, int z) {
        if (!Minecraft.getInstance().isSameThread() || level.getClass() != ClientLevel.class) {
            return null;
        }
        if (!checked) {
            if (patched()) {
                Guard.disable(Feature.LIGHT_PACKET_MARKS, "another mod changes light packets or terrain dirty marks");
                return null;
            }
            checked = true;
        }
        LevelExtractor renderer = ((ClientLevelAccess) level).antimatter$lightRenderer();
        if (renderer.getClass() != LevelExtractor.class || level.getLightEngine().getClass() != LevelLightEngine.class) {
            return null;
        }
        return new LightColumn(level, x, y, z, renderer::setSectionDirty);
    }

    public boolean extend(ClientLevel level, int x, int y, int z) {
        if (this.level != level || this.x != x || this.z != z) {
            return false;
        }
        int previous = this.lastY;
        this.lastY = y;
        boolean partial = markNew(x, y, z, previous, this.marker);
        if (partial && Feature.LIGHT_PROBE.on()) {
            LightStats.columnMarksSkipped += y == previous + 1 ? 18 : 9;
        }
        return partial;
    }

    /** The previous mark covered through previous + 1. Emit the remaining rows in vanilla's Z, X, Y order. */
    static boolean markNew(int x, int y, int z, int previous, Marker marker) {
        long gap = (long) y - previous;
        if (gap < 1 || gap > 2) {
            return false;
        }
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                if (gap == 2) {
                    marker.dirty(x + dx, y, z + dz);
                }
                marker.dirty(x + dx, y + 1, z + dz);
            }
        }
        return true;
    }

    private static boolean patched() {
        Set<String> changes = Set.of("queueSectionData", "updateSectionStatus");
        return !ForeignPatches.hits("net/minecraft/client/multiplayer/ClientPacketListener",
                        Set.of("readSectionList", "enableChunkLight")).isEmpty()
                || !ForeignPatches.hits("net/minecraft/world/level/lighting/LevelLightEngine", changes).isEmpty()
                || !ForeignPatches.hits("net/minecraft/world/level/lighting/LightEngine", changes).isEmpty()
                || !ForeignPatches.hits("net/minecraft/world/level/lighting/LayerLightSectionStorage", changes).isEmpty()
                || ForeignPatches.touching("net/minecraft/world/level/Level", "getLightEngine") != null
                || ForeignPatches.touching("net/minecraft/client/multiplayer/ClientChunkCache", "getLightEngine") != null
                || !ForeignPatches.hits("net/minecraft/client/multiplayer/ClientLevel",
                        Set.of("setSectionDirtyWithNeighbors", "getLightEngine", "getChunkSource")).isEmpty()
                || !ForeignPatches.hits("net/minecraft/client/renderer/extract/LevelExtractor",
                        Set.of("setSectionDirtyWithNeighbors", "setSectionDirty")).isEmpty()
                || ForeignPatches.touching("net/minecraft/client/renderer/ViewArea", "setDirty") != null
                || ForeignPatches.touching("net/minecraft/client/renderer/chunk/SectionRenderDispatcher$RenderSection", "setDirty") != null;
    }
}
