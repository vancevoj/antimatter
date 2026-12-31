package ee.vance.antimatter.terrain;

import ee.vance.antimatter.api.ShaderBridge;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.frame.FrameTimeline;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SectionOcclusionGraph;
import net.minecraft.client.renderer.chunk.RenderRegionCache;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.SectionPos;
import net.minecraft.world.phys.AABB;
import org.joml.Matrix4f;

/** Fill nearby gaps behind a resting camera after visible work has drained.
 * Only first builds, with the normal lighting, neighbour and graph checks.
 * The list used for drawing never includes the extra sections. */
public final class TurnReady extends Frustum {
    // Stop after a short idle fill, even when the camera remains still.
    private static final int MAX_MESHES = 1400;
    private static final int MAX_SECTIONS = 9000;
    private final ObjectArrayList<RenderSection> nearby = new ObjectArrayList<>();
    private long lastTick = Long.MIN_VALUE;
    private double x, y, z;
    private int still, built, cells, quiet;
    private long next;
    private boolean failed;
    static long prepared, solid;

    public TurnReady() {
        super(new Matrix4f(), new Matrix4f());
    }

    @Override
    public boolean isVisible(AABB box) {
        return box.minY < y + 48;
    }

    public void prepare(Camera camera, ClientLevel level, SectionOcclusionGraph graph, SectionRenderDispatcher dispatcher) {
        if (failed || level == null || !Terrain.active()) return;
        long tick = level.getGameTime();
        if (lastTick == tick && (still < 10 || quiet >= 6)) return;
        long now = FrameTimeline.begin();
        if (now < next) return;
        next = now + 12_000_000L;
        var eye = camera.getPosition();
        boolean moved = (tick != lastTick && tick != lastTick + 1) || eye.x != x || eye.y != y || eye.z != z;
        if (lastTick != tick && still < 10) still++;
        lastTick = tick;
        if (moved) {
            x = eye.x;
            y = eye.y;
            z = eye.z;
            built = cells = still = quiet = 0;
            return;
        }
        if (still < 10 || quiet >= 6 || built >= MAX_MESHES || cells >= MAX_SECTIONS
                || Feature.TERRAIN_OLED.on() || ShaderBridge.packActive()
                || dispatcher.getToBatchCount() != 0 || dispatcher.getToUpload() != 0) return;
        int spare = Math.min(6, dispatcher.getFreeBufferCount() - 1);
        if (spare < 1 || Terrain.usedBytes() > 96L * 1024 * 1024) return;
        try {
            long start = System.nanoTime();
            graph.addSectionsInFrustum(this, nearby);
            if (System.nanoTime() - start > 1_000_000) {
                quiet = 6;
                return;
            }
            RenderRegionCache cache = null;
            var light = level.getLightEngine();
            int count = 0, tasks = 0;
            for (int i = 0; i < nearby.size(); i++) {
                RenderSection section = nearby.get(i);
                if (!section.isDirty() || section.getCompiled() != SectionRenderDispatcher.CompiledSection.UNCOMPILED
                        || !section.hasAllNeighbors() || !light.lightOnInSection(SectionPos.of(section.getOrigin()))) continue;
                var origin = section.getOrigin();
                var column = level.getChunkSource().getChunk(origin.getX() >> 4, origin.getZ() >> 4, false);
                int index = level.getSectionIndex(origin.getY());
                if (column == null || index < 0 || index >= column.getSections().length) continue;
                boolean air = column.getSections()[index].hasOnlyAir();
                if (!air && count >= spare) continue;
                if (cache == null) cache = new RenderRegionCache();
                section.rebuildSectionAsync(dispatcher, cache);
                section.setNotDirty();
                prepared++;
                if (!air) {
                    count++;
                    solid++;
                    if (++built >= MAX_MESHES) break;
                }
                if (++cells >= MAX_SECTIONS || ++tasks >= 32 || System.nanoTime() - start > 300_000) break;
            }
            quiet = cache == null ? quiet + 1 : 0;
        } catch (Throwable failure) {
            failed = true;
            Log.warn("Idle section preparation disabled: " + failure);
        } finally {
            nearby.clear();
        }
    }
}
