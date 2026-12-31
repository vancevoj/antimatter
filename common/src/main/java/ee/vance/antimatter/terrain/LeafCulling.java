package ee.vance.antimatter.terrain;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.chunk.RenderChunkRegion;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.SimpleBakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.data.ModelData;

import java.lang.ref.WeakReference;
import java.util.WeakHashMap;

/** Evaluated during terrain builds. No camera-dependent choices or extra work per frame. */
public final class LeafCulling {
    private static final ThreadLocal<Probe> LOCAL = ThreadLocal.withInitial(Probe::new);

    private LeafCulling() {}

    /** Leaf culling draws see-through leaves whatever the graphics mode is: never the opaque ones of Fast graphics. */
    public static boolean seeThrough(boolean game) {
        return game || Feature.LEAF_CULL.on();
    }

    public static boolean hidden(BlockGetter world, BlockState state, BlockPos pos, Direction face) {
        if (!(world instanceof RenderChunkRegion region) || !Feature.LEAF_CULL.on()) return false;
        try {
            if (!eligible(state)) return false;
            return (LOCAL.get().mask(region, state, pos) & (1 << face.ordinal())) != 0;
        } catch (Throwable t) {
            Guard.fail(Feature.LEAF_CULL, t);
            return false;
        }
    }

    /** Use the same mask in both terrain compilers. Inventory and entity models are untouched. */
    public static BakedQuad surface(BlockGetter world, BlockState state, BlockPos pos, BakedQuad face) {
        if (!(state.getBlock() instanceof LeavesBlock) || !(world instanceof RenderChunkRegion region)
                || !Feature.LEAF_CULL.on()) return face;
        try {
            if (!eligible(state)) return face;
            int mask = LOCAL.get().mask(region, state, pos);
            return LeafTextures.select(face, LeafFill.variant(mask, face.getDirection().ordinal(),
                    pos.getX(), pos.getY(), pos.getZ()));
        } catch (Throwable error) {
            Guard.fail(Feature.LEAF_CULL, error);
            return face;
        }
    }

    private static boolean eligible(BlockState state) {
        return state.getFluidState().isEmpty() && !state.hasBlockEntity() && !state.hasOffsetFunction();
    }

    /** A section snapshot is immutable. Share the probe across one block's faces without retaining its world. */
    private static final class Probe implements LeafMask.Patch {
        private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        private WeakReference<RenderChunkRegion> lastRegion = new WeakReference<>(null);
        // A mixed canopy can alternate models on every face. Validate each immutable model
        // once per worker without keeping old resource packs alive after a reload.
        private final WeakHashMap<BakedModel, Boolean> cubes = new WeakHashMap<>();
        private long lastPos;
        private BlockState lastState;
        private int lastMask;
        private RenderChunkRegion reading;

        int mask(RenderChunkRegion region, BlockState state, BlockPos pos) {
            if (reading != null) return 0;
            long key = pos.asLong();
            if (!lastRegion.refersTo(region)) {
                lastRegion = new WeakReference<>(region);
            } else if (key == lastPos && lastState == state) {
                return lastMask;
            }
            lastState = state;
            lastPos = key;
            lastMask = 0;
            reading = region;
            try {
                if (cube(state)) lastMask = LeafMask.shared(pos.getX(), pos.getY(), pos.getZ(), this);
                return lastMask;
            } finally {
                reading = null;
            }
        }

        @Override
        public boolean leaf(int x, int y, int z) {
            BlockState other = reading.getBlockState(cursor.set(x, y, z));
            return other == lastState || (other.getBlock() instanceof LeavesBlock && eligible(other) && cube(other));
        }

        private boolean cube(BlockState state) {
            BakedModel model = Minecraft.getInstance().getBlockRenderer().getBlockModel(state);
            if (model.getClass() != SimpleBakedModel.class) return false;
            Boolean known = cubes.get(model);
            if (known != null) return known;
            boolean valid = cubeModel(model, state);
            cubes.put(model, valid);
            return valid;
        }
    }

    /** Leave custom foliage, crosses, extra detail and inset models alone. */
    private static boolean cubeModel(BakedModel model, BlockState state) {
        RandomSource random = RandomSource.create(0);
        if (!model.getQuads(state, null, random, ModelData.EMPTY, null).isEmpty()) return false;
        for (Direction side : Direction.values()) {
            var quads = model.getQuads(state, side, random, ModelData.EMPTY, null);
            if (quads.size() != 1) return false;
            BakedQuad quad = quads.getFirst();
            int[] v = quad.getVertices();
            if (quad.getDirection() != side || v.length != 32) return false;
            int corners = 0;
            for (int i = 0; i < 32; i += 8) {
                float x = Float.intBitsToFloat(v[i]);
                float y = Float.intBitsToFloat(v[i + 1]);
                float z = Float.intBitsToFloat(v[i + 2]);
                if ((x != 0 && x != 1) || (y != 0 && y != 1) || (z != 0 && z != 1)) return false;
                if (x * side.getStepX() + y * side.getStepY() + z * side.getStepZ()
                        != (side.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1 : 0)) return false;
                corners |= 1 << ((int) x + 2 * (int) y + 4 * (int) z);
            }
            if (Integer.bitCount(corners) != 4) return false;
        }
        return true;
    }
}
