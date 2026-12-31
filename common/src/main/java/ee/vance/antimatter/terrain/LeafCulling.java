package ee.vance.antimatter.terrain;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.block.dispatch.SingleVariant;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.SimpleModelWrapper;
import net.minecraft.client.resources.model.geometry.BakedQuad;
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
 * Leaves inside trees, decided while a section is built: no choice that depends on the camera, no work in a frame. What
 * counts as such a leaf and how its outer sides look is worked out here for both compilers: our own (mesher/Table and
 * Build) and the game's (mixin/leaves/LeafFaceMixin). As on 1.21.1 a shader pack changes nothing about it: a pack draws
 * the sides that are there, and without see-through leaves the game itself decides.
 */
public final class LeafCulling {
    /** A leaf that is a plain cube: its six faces, and the same with filled gaps (null: this texture has none). */
    public static final class Leaf {
        final BakedQuad[] faces;
        final BakedQuad[][] filled;

        private Leaf(BakedQuad[] faces, BakedQuad[][] filled) {
            this.faces = faces;
            this.filled = filled;
        }

        /** The six faces with filled gaps in one of the {@link #VARIANTS} ways, one per side, or null. */
        public List<BakedQuad> filled(int variant) {
            if (filled == null) return null;
            List<BakedQuad> out = new ArrayList<>(6);
            for (BakedQuad[] side : filled) out.add(side[variant]);
            return out;
        }
    }

    /** Leaves with other shapes, in water, or with models of a mod: they stay as they are. */
    private static final Leaf OTHER = new Leaf(null, null);
    public static final int ALL = 63, VARIANTS = 4;

    private record Known(BlockStateModelSet models, ConcurrentHashMap<BlockState, Leaf> leaves) {
    }

    private static volatile Known known = new Known(null, new ConcurrentHashMap<>());

    private LeafCulling() {
    }

    /** Leaf culling draws see-through leaves whatever the game's own setting says: never the opaque ones of Fast graphics. */
    public static boolean seeThrough(boolean game) {
        return game || Feature.LEAF_CULL.on();
    }

    /** The switch has changed: land with leaves is built once more. Nothing vanishes meanwhile, unless Fast graphics change between opaque and see-through leaves. */
    public static void changed(net.minecraft.client.Minecraft mc) {
        if (mc.level == null) return;
        if (mc.options.cutoutLeaves().get() && Feature.SECTION_LISTS.on()) ee.vance.antimatter.modern.SectionDraws.again();
        else mc.levelExtractor.allChanged();
    }

    /** The land is built with see-through leaves (seeThrough, taken over with the next rebuild of the world). */
    public static boolean on() {
        return Feature.LEAF_CULL.on() && LeavesBlock.cutoutLeaves;
    }

    /** The game's compiler begins a section: with the models it builds from, and see-through leaves or not. Sections that are compared with it keep all sides. */
    public static void begin(RenderSectionRegion region, BlockStateModelSet models, boolean seeThrough) {
        region.antimatter$models = region.antimatter$whole || !seeThrough ? null : models;
    }

    /** For the game's compiler: what is known of a block that is about to be built, or null when nothing is to be done for it. */
    public static Leaf leaf(RenderSectionRegion region, BlockState state) {
        BlockStateModelSet models = region.antimatter$models;
        if (models == null || !on() || !(state.getBlock() instanceof LeavesBlock)) return null;
        try {
            Leaf l = find(state, models);
            return l == OTHER ? null : l;
        } catch (Throwable t) {
            Guard.fail(Feature.LEAF_CULL, t);
            return null;
        }
    }

    /** One bit for every side that touches another such leaf. */
    public static int mask(RenderSectionRegion region, BlockState state, BlockPos pos) {
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        try {
            return LeafMask.shared(pos.getX(), pos.getY(), pos.getZ(), (x, y, z) -> {
                BlockState other = region.getBlockState(at.set(x, y, z));
                return other == state || other.getBlock() instanceof LeavesBlock && find(other, region.antimatter$models) != OTHER;
            });
        } catch (Throwable t) {
            Guard.fail(Feature.LEAF_CULL, t);
            return 0;
        }
    }

    /** The face to draw: with filled gaps when another leaf is right behind it. */
    public static BakedQuad surface(Leaf leaf, int mask, BlockPos pos, BakedQuad quad) {
        int side = quad.direction().ordinal();
        if (leaf.filled == null || leaf.faces[side] != quad) return quad;
        int variant = variant(mask, side, pos.getX(), pos.getY(), pos.getZ());
        return variant < 0 ? quad : leaf.filled[side][variant];
    }

    /** Which of the filled textures a side gets, -1: its own, because there is no leaf behind it. */
    public static int variant(int mask, int side, int x, int y, int z) {
        return LeafFill.variant(mask, side, x, y, z);
    }

    private static Leaf find(BlockState state, BlockStateModelSet models) {
        Known k = known;
        if (k.models != models) known = k = new Known(models, new ConcurrentHashMap<>()); // new resource packs
        Leaf l = k.leaves.get(state);
        if (l == null) k.leaves.put(state, l = look(state, models.get(state)));
        return l;
    }

    /** What a block state is with this model: null when the rule does not count for it. */
    public static Leaf of(BlockState state, BlockStateModel model) {
        if (!(state.getBlock() instanceof LeavesBlock)) return null;
        Leaf l = look(state, model);
        return l == OTHER ? null : l;
    }

    private static Leaf look(BlockState state, BlockStateModel model) {
        if (!state.getFluidState().isEmpty() || state.hasBlockEntity() || state.hasOffsetFunction()) return OTHER;
        if (model.getClass() != SingleVariant.class) return OTHER;
        List<BlockStateModelPart> parts = new ArrayList<>(1);
        model.collectParts(RandomSource.create(0), parts);
        if (parts.size() != 1 || parts.getFirst().getClass() != SimpleModelWrapper.class || !parts.getFirst().getQuads(null).isEmpty()) return OTHER;
        BakedQuad[] faces = new BakedQuad[6];
        for (Direction side : Direction.values()) {
            List<BakedQuad> quads = parts.getFirst().getQuads(side);
            if (quads.size() != 1 || quads.getFirst().direction() != side || !whole(quads.getFirst(), side)) return OTHER;
            faces[side.ordinal()] = quads.getFirst();
        }
        return new Leaf(faces, filled(faces));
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

    private static BakedQuad[][] filled(BakedQuad[] faces) {
        BakedQuad[][] all = new BakedQuad[6][];
        for (int side = 0; side < 6; side++) {
            BakedQuad q = faces[side];
            BakedQuad.MaterialInfo m = q.materialInfo();
            TextureAtlasSprite[] to = m.sprite().antimatter$filled;
            if (to == null) return null;
            all[side] = new BakedQuad[to.length];
            for (int i = 0; i < to.length; i++) {
                all[side][i] = new BakedQuad(q.position0(), q.position1(), q.position2(), q.position3(),
                        moved(q.packedUV0(), m.sprite(), to[i]), moved(q.packedUV1(), m.sprite(), to[i]), moved(q.packedUV2(), m.sprite(), to[i]), moved(q.packedUV3(), m.sprite(), to[i]),
                        q.direction(), new BakedQuad.MaterialInfo(to[i], m.layer(), m.itemRenderType(), m.itemGlintRenderType(), m.itemGlintSpecialRenderType(), m.tintIndex(),
                        m.shadeDirectionOverride(), m.lightEmission()));
            }
        }
        return all;
    }

    private static long moved(long uv, TextureAtlasSprite from, TextureAtlasSprite to) {
        float u = (UVPair.unpackU(uv) - from.getU0()) / (from.getU1() - from.getU0()), v = (UVPair.unpackV(uv) - from.getV0()) / (from.getV1() - from.getV0());
        return UVPair.pack(to.getU(u), to.getV(v));
    }
}
