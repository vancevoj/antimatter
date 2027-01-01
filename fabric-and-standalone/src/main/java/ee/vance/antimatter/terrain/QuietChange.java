package ee.vance.antimatter.terrain;

import ee.vance.antimatter.api.ShaderBridge;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.ForeignPatches;
import ee.vance.antimatter.core.Guard;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/**
 * A block change the client's terrain cannot show (feature terrain.dirtyMesh). Vanilla's {@code
 * LevelRenderer.blockChanged} marks the changed block's 3x3x3
 * neighbourhood for a remesh whatever changed, although its other path for the same change,
 * {@code setBlockDirty(pos, old, new)}, already skips states that vanilla's model manager puts in one render group
 * ({@code ModelManager.requiresRender}: same model, same colouring properties, same fluid). In a flight over new
 * terrain about nine in ten client block changes are leaves whose distance to a log was settled by the server's block
 * ticks; their sections (and the neighbours of border leaves) were meshed again with byte-identical results.
 *
 * <p>Here such a change marks nothing when, besides vanilla's own render group test, everything else a section mesh
 * reads from this block or about it is the same for both states at this position: block, render shape, no block
 * entity (block entities refresh their model data through same-state updates), solid render, light block, sky light
 * pass, shade brightness, view blocking, the full collision cube (AO face shape), emissive rendering, light emission, the legacy solid flag, the offset, the
 * occlusion shape and every face occlusion shape, the block's own face culling against each of its six neighbours and
 * theirs against it (skipRendering and NeoForge's face hiding), and a shader pack's block id and layer. Only blocks of
 * vanilla's own classes qualify (no mod overrides of rendering hooks), never a change to the same state, and nothing
 * when another mod (or the shader add-on) changes these renderer methods, since their callbacks would no longer run. Light is untouched: the state change keeps its light properties
 * (checked here too), so the light engine has nothing to redo.
 */
public final class QuietChange {
    private static final Direction[] DIRS = Direction.values();
    private static volatile int state; // 0 unchecked, 1 usable, -1 stepped aside
    public static final AtomicLong QUIET = new AtomicLong();
    public static final AtomicLong LOUD = new AtomicLong();

    private QuietChange() {
    }

    /** True: the change cannot alter any section mesh, so vanilla's 3x3x3 remesh marks are left out. Render thread. */
    public static boolean quiet(LevelRenderer renderer, BlockGetter level, BlockPos pos, BlockState a, BlockState b) {
        if (a == b || !Feature.DIRTY_MESH.on() || !usable(renderer)) {
            return false;
        }
        try {
            boolean q = same(level, pos, a, b);
            (q ? QUIET : LOUD).incrementAndGet();
            return q;
        } catch (Throwable t) {
            Guard.fail(Feature.DIRTY_MESH, t);
            return false;
        }
    }

    private static boolean usable(LevelRenderer renderer) {
        int s = state;
        if (s == 0) {
            synchronized (QuietChange.class) {
                if (state == 0) {
                    String r = LevelRenderer.class.getName();
                    boolean foreign = renderer.getClass() != LevelRenderer.class
                            || !ForeignPatches.hits(r, Set.of("blockChanged", "setBlockDirty"), true).isEmpty()
                            || !ForeignPatches.hits("net.minecraft.client.resources.model.ModelManager", Set.of("requiresRender")).isEmpty();
                    state = foreign ? -1 : 1;
                }
                s = state;
            }
        }
        return s > 0;
    }

    static boolean same(BlockGetter level, BlockPos pos, BlockState a, BlockState b) {
        if (a.getBlock() != b.getBlock() || !a.getBlock().getClass().getName().startsWith("net.minecraft.")) {
            return false;
        }
        if (Minecraft.getInstance().getModelManager().requiresRender(a, b)) {
            return false; // other model, colouring property or fluid
        }
        if (a.hasBlockEntity() || b.hasBlockEntity() || a.getRenderShape() != b.getRenderShape() || a.getRenderShape() == RenderShape.INVISIBLE
                && a.getFluidState().isEmpty()) {
            return false;
        }
        if (a.canOcclude() != b.canOcclude()
                || a.isSolidRender(level, pos) != b.isSolidRender(level, pos)
                || a.getLightBlock(level, pos) != b.getLightBlock(level, pos)
                || a.propagatesSkylightDown(level, pos) != b.propagatesSkylightDown(level, pos)
                || a.useShapeForLightOcclusion() != b.useShapeForLightOcclusion()
                || Float.compare(a.getShadeBrightness(level, pos), b.getShadeBrightness(level, pos)) != 0
                || a.isViewBlocking(level, pos) != b.isViewBlocking(level, pos)
                || a.isCollisionShapeFullBlock(level, pos) != b.isCollisionShapeFullBlock(level, pos)
                || a.emissiveRendering(level, pos) != b.emissiveRendering(level, pos)
                || a.getLightEmission(level, pos) != b.getLightEmission(level, pos)
                || a.isSolid() != b.isSolid()
                || a.hasOffsetFunction() != b.hasOffsetFunction()
                || a.antimatter$supportsExternalFaceHiding() != b.antimatter$supportsExternalFaceHiding()
                || !a.getOffset(level, pos).equals(b.getOffset(level, pos))
                || !shape(a.getOcclusionShape(level, pos), b.getOcclusionShape(level, pos))) {
            return false;
        }
        ShaderBridge.TerrainVertex tv = ShaderBridge.terrainVertex();
        if (tv != null && (tv.blockId(a) != tv.blockId(b) || tv.layer(a) != tv.layer(b))) {
            return false;
        }
        BlockPos.MutableBlockPos np = new BlockPos.MutableBlockPos();
        for (Direction d : DIRS) {
            if (!shape(a.getFaceOcclusionShape(level, pos, d), b.getFaceOcclusionShape(level, pos, d))) {
                return false;
            }
            np.setWithOffset(pos, d);
            BlockState n = level.getBlockState(np);
            Direction o = d.getOpposite();
            if (a.skipRendering(n, d) != b.skipRendering(n, d)
                    || n.skipRendering(a, o) != n.skipRendering(b, o)
                    || a.antimatter$hidesNeighborFace(level, pos, n, d) != b.antimatter$hidesNeighborFace(level, pos, n, d)
                    || n.antimatter$hidesNeighborFace(level, np, a, o) != n.antimatter$hidesNeighborFace(level, np, b, o)) {
                return false;
            }
        }
        return true;
    }

    private static boolean shape(VoxelShape x, VoxelShape y) {
        return x == y || !Shapes.joinIsNotEmpty(x, y, BooleanOp.NOT_SAME);
    }

    public static String line() {
        return "quiet block changes: " + "on" + ", " + QUIET.get() + " left unmarked, " + LOUD.get() + " marked";
    }
}
