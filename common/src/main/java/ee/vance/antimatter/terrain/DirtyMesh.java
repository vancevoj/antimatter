package ee.vance.antimatter.terrain;

import com.mojang.blaze3d.systems.RenderSystem;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.ForeignPatches;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.events.FastBus;
import ee.vance.antimatter.probe.Watch;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.client.event.AddSectionGeometryEvent;

import java.util.Set;

/** Shorten a single invalidation, never cache a dirty decision across changes, tasks or light batches. */
public final class DirtyMesh {
    private static boolean checked;
    private static boolean ranges;
    private static boolean slots;
    private static long duplicates;
    private static long skipped;
    private static long retained;

    private DirtyMesh() {
    }

    /** Both LevelRenderer.setSectionDirty overloads still run on their original paths. */
    public interface Target {
        void antimatter$invalidate(int x, int y, int z, boolean player, boolean range);
    }

    /** Called only on the render thread, once the renderer and its view have loaded. */
    private static void check() {
        String renderer = LevelRenderer.class.getName();
        String view = ViewArea.class.getName();
        String section = RenderSection.class.getName();
        if (ForeignPatches.registered(renderer).stream().noneMatch(m -> m.getClassName().equals(
                "ee.vance.antimatter.mixin.dirtymesh.LevelRendererDirtyMixin"))
                || ForeignPatches.registered(view).stream().noneMatch(m -> m.getClassName().equals(
                "ee.vance.antimatter.mixin.dirtymesh.ViewAreaDirtyMixin"))
                || ForeignPatches.registered(section).isEmpty()) {
            Guard.disable(Feature.DIRTY_MESH, "missing section hook metadata");
        } else if (ForeignPatches.touching(renderer, "setSectionDirty") != null
                || !ForeignPatches.hits(view, Set.of("setDirty", "getSectionIndex", "createSections")).isEmpty()
                || !ForeignPatches.hits(section, Set.of("setDirty", "getOrigin", "setOrigin", "reset")).isEmpty()) {
            Guard.disable(Feature.DIRTY_MESH, "another mod changes the view grid or its dirty calls");
        } else {
            ranges = ForeignPatches.hits(renderer, Set.of("setBlockDirty", "setBlocksDirty")).isEmpty();
            slots = ForeignPatches.hits(section, Set.of("createCompileTask", "rebuildSectionAsync", "compileSync",
                    "setCompiled", "updateGlobalBlockEntities")).isEmpty()
                    && ForeignPatches.touching("net.minecraft.client.renderer.chunk.SectionRenderDispatcher$RenderSection$RebuildTask", "doTask") == null
                    && ForeignPatches.touching("net.minecraft.client.renderer.chunk.SectionCompiler", "compile") == null
                    && ForeignPatches.touching("net.minecraft.client.renderer.chunk.RenderRegionCache", "createRegion") == null
                    && ForeignPatches.hits("net.minecraft.client.renderer.chunk.SectionRenderDispatcher",
                    Set.of("schedule", "rebuildSectionSync")).isEmpty()
                    && ForeignPatches.touching("net.neoforged.neoforge.client.ClientHooks", "gatherAdditionalRenderers") == null;
            Log.info("Terrain invalidation checks allow section ranges " + ranges + ", wrapped slot filtering " + slots);
        }
        checked = true;
    }

    private static boolean active(Object renderer, Object view, Level level) {
        if (!Feature.DIRTY_MESH.on() || !RenderSystem.isOnRenderThread() || renderer == null || renderer.getClass() != LevelRenderer.class
                || view == null || view.getClass() != ViewArea.class || level == null || level.getClass() != ClientLevel.class) {
            return false;
        }
        if (!checked) check();
        return true;
    }

    public static boolean compact(Object renderer, ViewArea view, Level level) {
        return active(renderer, view, level) && ranges;
    }

    /**
     * Visit the first occurrence of each section in the expanded block box, in Z, X, Y order.
     * In one call, repeated writes set the same flag or OR the same player bit into a held mark.
     * Leave reversed boxes and coordinates which can overflow vanilla's loop to the original code.
     */
    public static boolean mark(Target target, int x0, int y0, int z0, int x1, int y1, int z1, boolean player, boolean range) {
        if (!valid(x0, x1) || !valid(y0, y1) || !valid(z0, z1)) return false;
        int sx0 = (x0 - 1) >> 4, sy0 = (y0 - 1) >> 4, sz0 = (z0 - 1) >> 4;
        int sx1 = (x1 + 1) >> 4, sy1 = (y1 + 1) >> 4, sz1 = (z1 + 1) >> 4;
        for (int z = sz0; z <= sz1; z++) {
            for (int x = sx0; x <= sx1; x++) {
                for (int y = sy0; y <= sy1; y++) {
                    target.antimatter$invalidate(x, y, z, player, range);
                }
            }
        }
        if (Watch.on()) {
            duplicates += (x1 - (long) x0 + 3) * (y1 - (long) y0 + 3) * (z1 - (long) z0 + 3)
                    - (long) (sx1 - sx0 + 1) * (sy1 - sy0 + 1) * (sz1 - sz0 + 1);
        }
        return true;
    }

    private static boolean valid(int min, int max) {
        return min <= max && min > Integer.MIN_VALUE && max < Integer.MAX_VALUE - 1;
    }

    /** Test the actual slot after any light hold. Moving a slot resets it to dirty and uncompiled. */
    public static boolean shouldMark(LevelRenderer renderer, Object view, Level level, RenderSection section, int x, int y, int z) {
        if (!active(renderer, view, level) || !slots || section.getClass() != RenderSection.class) return true;
        BlockPos origin = section.getOrigin();
        if (!wrapped(x, y, z, origin.getX(), origin.getY(), origin.getZ())) return true;
        // A geometry listener can make even a rebuild at an unrelated position observable.
        boolean keep = !section.getCompiled().isEmpty(net.minecraft.client.renderer.RenderType.translucent())
                || !FastBus.silent(AddSectionGeometryEvent.class);
        if (Watch.on()) {
            if (keep) retained++;
            else skipped++;
        }
        return keep;
    }

    static boolean wrapped(int x, int y, int z, int ox, int oy, int oz) {
        return ((ox | oy | oz) & 15) == 0 && (x != (ox >> 4) || y != (oy >> 4) || z != (oz >> 4));
    }

    static String stats() {
        return "Dirty mesh skipped " + duplicates + " duplicate marks and " + skipped
                + " wrapped marks, kept " + retained + " wrapped marks for translucent layers or geometry listeners";
    }

    static void resetStats() {
        duplicates = skipped = retained = 0;
    }
}
