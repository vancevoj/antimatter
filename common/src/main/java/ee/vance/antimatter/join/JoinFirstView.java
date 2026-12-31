package ee.vance.antimatter.join;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.mixin.joinmesh.ClientPacketListenerMeshAccessor;
import ee.vance.antimatter.mixin.joinmesh.LevelRendererViewAccessor;
import ee.vance.antimatter.mixin.joinmesh.ViewAreaAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.LevelLoadStatusManager;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.RenderRegionCache;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.chunk.status.ChunkStatus;

/**
 * First view after joining, respawning or changing dimension (vanilla section renderer only; Sodium and its forks
 * schedule their own meshes):
 * <ol>
 *   <li><b>The player's own section on the spot.</b> "Loading terrain" waits for exactly one mesh, the section the
 *       player stands in. Vanilla meshes it only once the section occlusion graph (rebuilt on a shared background
 *       thread, behind the server's chunk work) has reached it and a worker has taken it from the back of the initial
 *       mesh queue. While that screen is up, its first mesh is built at once on the render thread, through vanilla's
 *       own synchronous path (the one the "Chunk Builder: Nearby" option uses), as soon as its chunk and light are in.</li>
 *   <li><b>Nearest first.</b> Vanilla queues every section's first mesh in arrival order. During the first view, first
 *       meshes within two chunks of the camera use vanilla's distance-sorted queue instead (the one it uses for
 *       re-meshes), so the surroundings fill in from the player outwards.</li>
 *   <li><b>Graph without the queue.</b> While the loading screen is up, the occlusion graph's full rebuild runs on the
 *       render thread instead of waiting in the background pool behind world generation.</li>
 * </ol>
 * Meshes are built by the same code from the same world data; only when and in which order changes.
 */
public final class JoinFirstView {
    private static final long WINDOW_NS = 15_000_000_000L;
    private static final double NEAR_SQ = 40.0 * 40.0;

    private static volatile long beganNs;
    private static int syncMeshes;
    private static int nearFirst;
    private static int inlineGraphs;

    private JoinFirstView() {
    }

    /** startWaitingForNewLevel: a new first view begins. */
    public static void begin() {
        beganNs = System.nanoTime();
    }

    /** First view window (render or worker threads). */
    public static boolean active() {
        return Feature.JOIN_FIRST_VIEW.on() && beganNs != 0 && System.nanoTime() - beganNs < WINDOW_NS;
    }

    /** The loading screen still waits for the player's section. Render thread. */
    public static boolean loading(Minecraft mc) {
        if (!active() || mc.getConnection() == null) {
            return false;
        }
        LevelLoadStatusManager m = ((ClientPacketListenerMeshAccessor) mc.getConnection()).antimatter$meshLevelLoadStatusManager();
        return m != null && !m.levelReady();
    }

    /** LevelRenderer.compileSections HEAD: mesh the player's section now if it is the one the screen waits for. */
    public static void compileNow(LevelRenderer lr) {
        Minecraft mc = Minecraft.getInstance();
        try {
            if (!loading(mc) || mc.level == null) {
                return;
            }
            BlockPos cam = mc.gameRenderer.getMainCamera().getBlockPosition();
            if (mc.level.isOutsideBuildHeight(cam.getY())) {
                return;
            }
            ViewArea va = ((LevelRendererViewAccessor) lr).antimatter$viewArea();
            if (va == null) {
                return;
            }
            SectionRenderDispatcher.RenderSection rs = ((ViewAreaAccessor) va).antimatter$getRenderSectionAt(cam);
            if (rs == null || !rs.isDirty() || rs.getCompiled() != SectionRenderDispatcher.CompiledSection.UNCOMPILED) {
                return;
            }
            SectionPos sp = SectionPos.of(rs.getOrigin());
            if (mc.level.getChunk(sp.x(), sp.z(), ChunkStatus.FULL, false) == null || !mc.level.getLightEngine().lightOnInSection(sp)) {
                return;
            }
            // Vanilla's own synchronous rebuild (LevelRenderer.compileSections, "nearby" chunk updates).
            lr.getSectionRenderDispatcher().rebuildSectionSync(rs, new RenderRegionCache());
            rs.setNotDirty();
            syncMeshes++;
        } catch (Throwable t) {
            Guard.fail(Feature.JOIN_FIRST_VIEW, t);
        }
    }

    /** createCompileTask: a first mesh near the camera goes to the distance-sorted queue during the first view. */
    public static boolean nearFirst(BlockPos origin) {
        try {
            if (!active()) {
                return false;
            }
            var cam = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
            double dx = origin.getX() + 8 - cam.x;
            double dy = origin.getY() + 8 - cam.y;
            double dz = origin.getZ() + 8 - cam.z;
            if (dx * dx + dy * dy + dz * dz <= NEAR_SQ) {
                nearFirst++;
                return true;
            }
            return false;
        } catch (Throwable t) {
            Guard.fail(Feature.JOIN_FIRST_VIEW, t);
            return false;
        }
    }

    /** SectionOcclusionGraph.scheduleFullUpdate: run on the render thread while the loading screen is up. */
    public static boolean inlineGraph() {
        Minecraft mc = Minecraft.getInstance();
        // Only while the screen still waits for the player's own section (after a respawn in the same place it is
        // already meshed, and the rebuild would only cost render thread time).
        boolean yes = mc.isSameThread() && loading(mc) && mc.player != null
                && !mc.levelRenderer.isSectionCompiled(mc.gameRenderer.getMainCamera().getBlockPosition());
        if (yes) {
            inlineGraphs++;
        }
        return yes;
    }

    public static String report() {
        return "First view: " + syncMeshes + " player sections meshed on the spot, " + nearFirst + " near meshes first, "
                + inlineGraphs + " graph rebuilds inline" + (Feature.JOIN_FIRST_VIEW.on() ? "" : " (off)");
    }
}
