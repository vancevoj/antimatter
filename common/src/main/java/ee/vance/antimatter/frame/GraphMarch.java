package ee.vance.antimatter.frame;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.ForeignPatches;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.mixin.lessgarbage.ViewAreaMarchAccess;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.phys.Vec3;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.Set;

/**
 * frame.lessGarbage: the occlusion graph's line of sight test, on plain numbers.
 *
 * <p>For every neighbour of a section more than 60 blocks from the camera, vanilla's graph walk marches from the
 * neighbour's near corner toward the camera in steps of the section diagonal and gives the neighbour up when a step lands
 * in a section the walk has not reached; each step makes two vectors and a position (11 MB/s on the workers in flight,
 * where the graph is rebuilt every few frames). Here the same march runs first on doubles, step by step in
 * vanilla's arithmetic and order (the same subtractions, the same normalize with its threshold, the same scale and
 * sums, the same floor to a position). When it reaches the camera's 60 block sphere (vanilla would go on with the
 * neighbour), vanilla is handed the camera as the starting point, so its own loop ends at once with the same verdict;
 * otherwise vanilla runs its own march from the real start and gives the neighbour up itself.
 */
public final class GraphMarch {
    private static final double DIAGONAL = Math.ceil(Math.sqrt(3.0) * 16.0);
    private static final ThreadLocal<Object[]> NODES = new ThreadLocal<>();
    private static volatile int state; // 0 unknown, 1 ours, -1 vanilla's
    /** GraphStorage.sectionToNodeMap and SectionToNodeMap.nodes (package-private classes). */
    private static final VarHandle NODE_MAP;
    private static final VarHandle NODE_ARRAY;

    static {
        VarHandle a = null;
        VarHandle b = null;
        try {
            Class<?> storage = Class.forName("net.minecraft.client.renderer.SectionOcclusionGraph$GraphStorage");
            Class<?> map = Class.forName("net.minecraft.client.renderer.SectionOcclusionGraph$SectionToNodeMap");
            Class<?> node = Class.forName("net.minecraft.client.renderer.SectionOcclusionGraph$Node");
            a = MethodHandles.privateLookupIn(storage, MethodHandles.lookup()).findVarHandle(storage, "sectionToNodeMap", map);
            b = MethodHandles.privateLookupIn(map, MethodHandles.lookup()).findVarHandle(map, "nodes", node.arrayType());
        } catch (Throwable t) {
            ee.vance.antimatter.core.Log.warn("frame.lessGarbage: the occlusion graph's node table is not reachable (" + t + "), its sight test stays vanilla's");
        }
        NODE_MAP = a;
        NODE_ARRAY = b;
    }

    private GraphMarch() {
    }

    private static boolean usable() {
        if (!Feature.FRAME_GARBAGE.on()) {
            return false;
        }
        int s = state;
        if (s == 0) {
            String hit = ForeignPatches.text(ForeignPatches.hits("net/minecraft/client/renderer/SectionOcclusionGraph", Set.of("runUpdates")));
            String hit2 = ForeignPatches.touching("net/minecraft/client/renderer/ViewArea", "getRenderSectionAt");
            s = hit == null && hit2 == null ? 1 : -1;
            if (s < 0) {
                ee.vance.antimatter.core.Log.info("frame.lessGarbage: the occlusion graph's sight test stays vanilla's (" + (hit != null ? hit : hit2) + ")");
            }
            state = s;
        }
        return s > 0;
    }

    /** runUpdates HEAD: the walk's node table (worker or render thread). */
    public static void begin(Object storage) {
        try {
            NODES.set(NODE_ARRAY != null && usable() ? (Object[]) NODE_ARRAY.get(NODE_MAP.get(storage)) : null);
        } catch (Throwable t) {
            Guard.fail(Feature.FRAME_GARBAGE, t);
            NODES.set(null);
        }
    }

    public static void end() {
        NODES.remove();
    }

    /** The march's first point: the camera when the line of sight holds (vanilla's loop then ends at once), else vanilla's. */
    public static Vec3 start(ViewArea area, Vec3 camera, double x, double y, double z, Operation<Vec3> original) {
        Object[] nodes = NODES.get();
        if (nodes == null || area == null || camera == null) {
            return original.call(x, y, z);
        }
        try {
            if (sees(area, nodes, camera, x, y, z)) {
                return camera;
            }
        } catch (Throwable t) {
            Guard.fail(Feature.FRAME_GARBAGE, t);
            NODES.set(null);
        }
        return original.call(x, y, z);
    }

    /** Whether the walk has reached the section holding a block (tests answer from a table). */
    interface Cells {
        boolean reached(int x, int y, int z);
    }

    /** The game's cells for one thread: the view area's section at a block, reached when the walk has a node for it. */
    private static final class GameCells implements Cells {
        final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        ViewAreaMarchAccess area;
        Object[] nodes;

        @Override
        public boolean reached(int x, int y, int z) {
            SectionRenderDispatcher.RenderSection rs = area.antimatter$marchSectionAt(pos.set(x, y, z));
            if (rs == null) {
                return false;
            }
            int i = rs.index;
            return i >= 0 && i < nodes.length && nodes[i] != null;
        }
    }

    private static final ThreadLocal<GameCells> CELLS = ThreadLocal.withInitial(GameCells::new);

    static boolean sees(ViewArea area, Object[] nodes, Vec3 camera, double vx, double vy, double vz) {
        LevelHeightAccessor h = area.getLevelHeightAccessor();
        GameCells c = CELLS.get();
        c.area = (ViewAreaMarchAccess) area;
        c.nodes = nodes;
        try {
            return sees(camera.x, camera.y, camera.z, vx, vy, vz, h.getMinBuildHeight(), h.getMaxBuildHeight(), c);
        } finally {
            c.area = null;
            c.nodes = null;
        }
    }

    /** Vanilla's march in its arithmetic: true when it would end inside 60 blocks of the camera or leave the build height. */
    static boolean sees(double cx, double cy, double cz, double vx, double vy, double vz, int minY, int maxY, Cells cells) {
        // vec3 = camera.subtract(start).normalize().scale(DIAGONAL)
        double dx = cx + -vx;
        double dy = cy + -vy;
        double dz = cz + -vz;
        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        double sx;
        double sy;
        double sz;
        if (len < 1.0E-4) {
            sx = 0.0 * DIAGONAL;
            sy = 0.0 * DIAGONAL;
            sz = 0.0 * DIAGONAL;
        } else {
            sx = dx / len * DIAGONAL;
            sy = dy / len * DIAGONAL;
            sz = dz / len * DIAGONAL;
        }
        while (true) {
            double ex = cx + -vx;
            double ey = cy + -vy;
            double ez = cz + -vz;
            if (!(ex * ex + ey * ey + ez * ez > 3600.0)) {
                return true;
            }
            vx = vx + sx;
            vy = vy + sy;
            vz = vz + sz;
            if (vy > (double) maxY || vy < (double) minY) {
                return true;
            }
            if (!cells.reached(Mth.floor(vx), Mth.floor(vy), Mth.floor(vz))) {
                return false;
            }
        }
    }
}
