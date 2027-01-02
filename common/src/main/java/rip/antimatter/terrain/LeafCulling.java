package rip.antimatter.terrain;

import rip.antimatter.core.Feature;
import rip.antimatter.core.Guard;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.BlockModelPart;
import net.minecraft.client.renderer.block.model.BlockStateModel;
import net.minecraft.client.renderer.block.model.SimpleModelWrapper;
import net.minecraft.client.renderer.block.model.SingleVariant;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Vector3fc;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Leaves inside trees, decided while a section is built: no choice that depends on the camera, no work in a frame. A
 * shader pack changes nothing about it: a pack draws the sides that are there, and without see-through leaves the game
 * itself decides.
 */
public final class LeafCulling {
    /** A leaf that is a plain cube: its six faces, each alone in a list as the game wants it, and the same with filled gaps (null: this texture has none). */
    private static final class Leaf {
        final BlockStateModel model;
        final BlockModelPart part;
        final List<BakedQuad>[] faces;
        final List<BakedQuad>[][] filled;

        Leaf(BlockStateModel model, BlockModelPart part, List<BakedQuad>[] faces, List<BakedQuad>[][] filled) {
            this.model = model;
            this.part = part;
            this.faces = faces;
            this.filled = filled;
        }
    }

    public static final int ALL = 63, VARIANTS = 4;
    private static final ConcurrentHashMap<BlockState, Leaf> KNOWN = new ConcurrentHashMap<>();

    private LeafCulling() {
    }

    /** Leaf culling draws see-through leaves whatever the game's own setting says: never the opaque ones of Fast graphics. */
    public static boolean seeThrough(boolean game) {
        return game || Feature.LEAF_CULL.on();
    }

    /** The switch has changed: the land is built once more. */
    public static void changed(net.minecraft.client.Minecraft mc) {
        if (mc.level != null) mc.levelRenderer.allChanged();
    }

    /** The land is built with see-through leaves (seeThrough, taken over with the next rebuild of the world). */
    public static boolean on() {
        return Feature.LEAF_CULL.on() && LeavesBlock.cutoutLeaves;
    }

    /** A leaf block without the sides that touch other leaves. Null: leaves on all sides. */
    private record Shown(BlockStateModel of, BlockModelPart part) implements BlockStateModel {
        @Override
        public void collectParts(RandomSource random, List<BlockModelPart> to) {
            if (part != null) to.add(part);
        }

        @Override
        public TextureAtlasSprite particleIcon() {
            return of.particleIcon();
        }
    }

    /** The leaf block a thread builds now, until its model was asked for. */
    private static final class Next {
        RenderSectionRegion region;
        BlockState state;
        int x, y, z;
    }

    private static final ThreadLocal<Next> NEXT = ThreadLocal.withInitial(Next::new);

    /** A section's builder comes to this block. */
    public static void next(RenderSectionRegion region, BlockPos pos, BlockState state) {
        if (!(state.getBlock() instanceof LeavesBlock) || !on() || region.antimatter$whole) return;
        Next n = NEXT.get();
        n.region = region;
        n.state = state;
        n.x = pos.getX();
        n.y = pos.getY();
        n.z = pos.getZ();
    }

    /** A section is built. */
    public static void done() {
        NEXT.get().region = null;
    }

    /** What to build a leaf block from: only the sides that are to be drawn. Everywhere else, and for leaves of other shapes, the model itself. */
    public static BlockStateModel model(BlockState state, BlockStateModel model, BlockRenderDispatcher models) {
        Next n = NEXT.get();
        RenderSectionRegion region = n.region;
        if (region == null || n.state != state) return model;
        n.region = null; // once: what is asked below are the models of the neighbours
        try {
            Leaf leaf = find(state, model);
            if (leaf.part == null) return model;
            BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
            int x = n.x, y = n.y, z = n.z, mask = LeafMask.shared(x, y, z, (i, j, k) -> {
                BlockState other = region.getBlockState(at.set(i, j, k));
                return other == state || other.getBlock() instanceof LeavesBlock && find(other, models.getBlockModel(other)).part != null;
            });
            return new Shown(model, mask == ALL ? null : new LeafSides(leaf.part, side(leaf, mask, 0, x, y, z), side(leaf, mask, 1, x, y, z), side(leaf, mask, 2, x, y, z), side(leaf, mask, 3, x, y, z), side(leaf, mask, 4, x, y, z), side(leaf, mask, 5, x, y, z)));
        } catch (Throwable t) {
            Guard.fail(Feature.LEAF_CULL, t);
            return model;
        }
    }

    /** Nothing towards another leaf; with filled gaps where another leaf is right behind the face. */
    private static List<BakedQuad> side(Leaf leaf, int mask, int side, int x, int y, int z) {
        if ((mask & 1 << side) != 0) return List.of();
        int variant = leaf.filled == null ? -1 : LeafFill.variant(mask, side, x, y, z);
        return variant < 0 ? leaf.faces[side] : leaf.filled[side][variant];
    }

    /** With new resource packs every model is another one. */
    private static Leaf find(BlockState state, BlockStateModel model) {
        Leaf l = KNOWN.get(state);
        if (l == null || l.model != model) KNOWN.put(state, l = look(state, model));
        return l;
    }

    @SuppressWarnings("unchecked")
    private static Leaf look(BlockState state, BlockStateModel model) {
        Leaf other = new Leaf(model, null, null, null); // other shapes, in water, or models of a mod: they stay as they are
        if (!state.getFluidState().isEmpty() || state.hasBlockEntity() || state.hasOffsetFunction()) return other;
        if (model.getClass() != SingleVariant.class) return other;
        List<BlockModelPart> parts = new ArrayList<>(1);
        model.collectParts(RandomSource.create(0), parts);
        if (parts.size() != 1 || parts.getFirst().getClass() != SimpleModelWrapper.class || !parts.getFirst().getQuads(null).isEmpty()) return other;
        List<BakedQuad>[] faces = new List[6];
        for (Direction side : Direction.values()) {
            List<BakedQuad> quads = parts.getFirst().getQuads(side);
            if (quads.size() != 1 || quads.getFirst().direction() != side || !whole(quads.getFirst(), side)) return other;
            faces[side.ordinal()] = List.of(quads.getFirst());
        }
        return new Leaf(model, parts.getFirst(), faces, filled(faces));
    }

    /** Whether a quad covers its whole side of the block. */
    private static boolean whole(BakedQuad quad, Direction side) {
        int corners = 0;
        for (int i = 0; i < 4; i++) {
            Vector3fc p = quad.position(i);
            float x = p.x(), y = p.y(), z = p.z();
            if (x != 0 && x != 1 || y != 0 && y != 1 || z != 0 && z != 1) return false;
            if (x * side.getStepX() + y * side.getStepY() + z * side.getStepZ() != (side.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1 : 0)) return false;
            corners |= 1 << (int) x + 2 * (int) y + 4 * (int) z;
        }
        return Integer.bitCount(corners) == 4;
    }

    @SuppressWarnings("unchecked")
    private static List<BakedQuad>[][] filled(List<BakedQuad>[] faces) {
        List<BakedQuad>[][] all = new List[6][];
        for (int side = 0; side < 6; side++) {
            BakedQuad q = faces[side].getFirst();
            TextureAtlasSprite from = q.sprite();
            TextureAtlasSprite[] to = from.antimatter$filled;
            if (to == null) return null;
            all[side] = new List[to.length];
            for (int i = 0; i < to.length; i++) {
                all[side][i] = List.of(new BakedQuad(q.position0(), q.position1(), q.position2(), q.position3(),
                        moved(q.packedUV0(), from, to[i]), moved(q.packedUV1(), from, to[i]), moved(q.packedUV2(), from, to[i]), moved(q.packedUV3(), from, to[i]),
                        q.tintIndex(), q.direction(), to[i], q.shade(), q.lightEmission()));
            }
        }
        return all;
    }

    private static long moved(long uv, TextureAtlasSprite from, TextureAtlasSprite to) {
        float u = (UVPair.unpackU(uv) - from.getU0()) / (from.getU1() - from.getU0()), v = (UVPair.unpackV(uv) - from.getV0()) / (from.getV1() - from.getV0());
        return UVPair.pack(to.getU(u), to.getV(v));
    }
}
