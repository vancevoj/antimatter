package ee.vance.antimatter.mesher;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.MultiPartBakedModel;
import net.minecraft.client.resources.model.SimpleBakedModel;
import net.minecraft.client.resources.model.WeightedBakedModel;
import net.minecraft.util.random.WeightedEntry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.client.ChunkRenderTypeSet;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.common.util.TriState;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * What the mesher needs to know about one block state, computed once per model generation. Everything here is a pure
 * function of the state (vanilla caches the same facts per state, or the method takes nothing but the state); anything
 * that depends on the position or the level is left to the call sites.
 */
public final class StateInfo {
    static final int SOLID_NO = 0;
    static final int SOLID_YES = 1;
    static final int SOLID_ASK = 2;

    /** Bumped when models are replaced or a state is sent back to vanilla's path; stale infos are rebuilt. */
    private static volatile int generation = 1;
    private static final AtomicInteger NEXT_ID = new AtomicInteger(1);
    /** States found to mesh differently from vanilla (runtime proof): they go through vanilla's per-block path. */
    private static final Set<BlockState> DENIED = ConcurrentHashMap.newKeySet();
    /** False when a foreign mixin changes SimpleBakedModel: then no model is treated as simple. */
    static volatile boolean simpleOk = true;
    /** False when a foreign mixin changes WeightedBakedModel or WeightedRandom. */
    static volatile boolean weightedOk = true;
    /** False when a foreign mixin changes MultiPartBakedModel. */
    static volatile boolean multipartOk = true;

    final int gen;
    /** Small id for the face culling memo. */
    final int id;
    final BlockState state;
    /** Nothing to do for this state: no model, no fluid, no block entity, never opaque. */
    final boolean skip;
    final int solid;
    final boolean blockEntity;
    final boolean fluid;
    final boolean model;
    final BakedModel baked;
    final boolean canOcclude;
    /** Face occlusion shapes come from the state's own cache (no level or position involved). */
    final boolean pureFaces;
    /** Bit per direction (3D data value): pure face shape that is exactly the full square. */
    final int fullFaces;
    /** Bit per direction: pure face shape that is non-empty and inside the unit cube. */
    final int unitFaces;
    /** The block overrides NeoForge's hidesNeighborFace (may read the level). */
    final boolean hidesNeighbors;
    /** The block overrides skipRendering (vanilla's default answers false). */
    final boolean skipsFaces;
    /** Use the same leaf face hook as the standard compiler, including its model and graphics checks. */
    final boolean checkLeaves;
    /** Exactly vanilla's SimpleBakedModel: quads, render types and AO mode do not depend on random, data or level. */
    final boolean simple;
    final Fixed one;
    /** Vanilla's WeightedBakedModel over SimpleBakedModels: the drawn model depends on the block seed only. */
    final boolean weighted;
    final Fixed[] kids;
    final int[] weights;
    final int totalWeight;
    /** AO mode of simple and weighted models (state only). */
    final TriState ao;
    /**
     * Render types of a pure model that emits nothing when all six neighbours show it a full face: no unculled quads,
     * and every side with quads is a non-empty face inside the unit cube (so a full neighbour face culls it). Null when
     * that does not hold or the drawn model could change the render types.
     */
    final RenderType[] hiddenLayers;
    /** Every quad of a simple model has vanilla's 32-int layout. */
    final boolean plainQuads;
    /** Meshed by vanilla's own per-block code (unknown or denied). */
    final boolean vanillaOnly;
    /** Drawn by a renderer that only the loader's own chunk building knows: its section goes there whole. */
    final boolean loaderOnly;
    final boolean hasOffset;
    /**
     * terrain.farTerrain: a small decorative block that far sections leave out (cutout layers only, no collision, no
     * occlusion, no light, no block entity; a fluid in the block is still drawn): grass, flowers, ferns, saplings, kelp,
     * seagrass, sugar cane, vines. Rails, redstone wire and tripwire stay. Computed on first use.
     */
    private byte farSkip = -1;
    /** Layer index (FarTerrain.layer) and quad count of the model a far section leaves out (0 when not known). */
    int farLayer;
    int farQuads;
    /**
     * Part of (or next to) a section whose fast mesh matched vanilla's byte for byte in a verification. Written by any
     * mesh worker without a lock: a stale false only verifies one more section.
     */
    boolean checked;

    private StateInfo(BlockState s, int gen) {
        this.gen = gen;
        this.id = NEXT_ID.getAndIncrement();
        this.state = s;
        Block block = s.getBlock();
        this.blockEntity = s.hasBlockEntity();
        this.fluid = !s.getFluidState().isEmpty();
        this.model = s.getRenderShape() == RenderShape.MODEL;
        this.hasOffset = s.hasOffsetFunction();
        boolean dynamicShape = block.hasDynamicShape();
        this.canOcclude = s.canOcclude();
        if (dynamicShape) {
            this.solid = SOLID_ASK;
        } else {
            this.solid = s.isSolidRender(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) ? SOLID_YES : SOLID_NO;
        }
        this.skip = !blockEntity && !fluid && !model && solid == SOLID_NO;
        this.pureFaces = !dynamicShape && canOcclude;
        int full = 0;
        int unit = 0;
        if (pureFaces) {
            for (Direction d : Direction.values()) {
                VoxelShape face = s.getFaceOcclusionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, d);
                if (face == Shapes.block()) {
                    full |= 1 << d.ordinal();
                }
                if (!face.isEmpty() && inUnit(face)) {
                    unit |= 1 << d.ordinal();
                }
            }
        }
        this.fullFaces = full;
        this.unitFaces = unit;
        this.hidesNeighbors = HIDES.get(block.getClass());
        this.skipsFaces = SKIPS.get(block.getClass());
        this.checkLeaves = (ee.vance.antimatter.core.Feature.LEAF_CULL.onAtStart() || ee.vance.antimatter.core.Live.ready(ee.vance.antimatter.core.Feature.LEAF_CULL))
                && block instanceof net.minecraft.world.level.block.LeavesBlock;
        BakedModel bm = null;
        Fixed one = null;
        Fixed[] kids = null;
        int[] weights = null;
        int total = 0;
        TriState ao = null;
        boolean plain = true;
        if (model) {
            bm = Minecraft.getInstance().getBlockRenderer().getBlockModel(s);
            if (simpleOk && bm.getClass() == SimpleBakedModel.class) {
                one = new Fixed(s, bm);
                plain = one.plain;
                ao = bm.useAmbientOcclusion(s, ModelData.EMPTY, null);
            } else if (simpleOk && weightedOk && bm.getClass() == WeightedBakedModel.class) {
                var acc = (ee.vance.antimatter.mixin.mesher.WeightedBakedModelAccess) bm;
                List<WeightedEntry.Wrapper<BakedModel>> list = acc.antimatter$list();
                boolean allSimple = !list.isEmpty() && acc.antimatter$totalWeight() > 0;
                for (WeightedEntry.Wrapper<BakedModel> w : list) {
                    allSimple &= w.data().getClass() == SimpleBakedModel.class;
                }
                if (allSimple) {
                    kids = new Fixed[list.size()];
                    weights = new int[list.size()];
                    for (int i = 0; i < kids.length; i++) {
                        kids[i] = new Fixed(s, list.get(i).data());
                        weights[i] = list.get(i).getWeight().asInt();
                        plain &= kids[i].plain;
                    }
                    total = acc.antimatter$totalWeight();
                    // WeightedBakedModel asks its first model for the AO mode, whichever model it draws.
                    ao = list.get(0).data().useAmbientOcclusion(s, ModelData.EMPTY, null);
                }
            } else if (simpleOk && multipartOk && bm.getClass() == MultiPartBakedModel.class) {
                MultiPartBakedModel mp = (MultiPartBakedModel) bm;
                var selectors = ((ee.vance.antimatter.mixin.mesher.MultiPartBakedModelAccess) mp).antimatter$selectors();
                java.util.BitSet matched = mp.getSelectors(s);
                List<BakedModel> parts = new java.util.ArrayList<>();
                boolean allSimple = !selectors.isEmpty();
                for (int i = 0; i < matched.length(); i++) {
                    if (matched.get(i)) {
                        BakedModel p = selectors.get(i).getRight();
                        allSimple &= p.getClass() == SimpleBakedModel.class;
                        parts.add(p);
                    }
                }
                for (var sel : selectors) {
                    allSimple &= sel.getRight().getClass() == SimpleBakedModel.class;
                }
                if (allSimple) {
                    one = new Fixed(s, parts);
                    plain = one.plain;
                    // MultiPartBakedModel asks its first part (matched or not) for the AO mode.
                    ao = selectors.get(0).getRight().useAmbientOcclusion(s, ModelData.EMPTY, null);
                }
            }
        }
        this.baked = bm;
        this.one = one;
        this.kids = kids;
        this.weights = weights;
        this.totalWeight = total;
        this.simple = one != null;
        this.weighted = kids != null;
        this.ao = ao;
        this.plainQuads = plain;
        this.loaderOnly = bm != null && ee.vance.antimatter.platform.Seam.ownRenderer(bm) || !s.getFluidState().isEmpty() && ee.vance.antimatter.platform.Seam.ownFluid(s.getFluidState());
        this.vanillaOnly = DENIED.contains(s) || ((one != null || kids != null) && !plain);
        RenderType[] hidden = null;
        if (one != null) {
            hidden = hiddenWhenEnclosed(one, unit) ? one.layers : null;
        } else if (kids != null) {
            boolean ok = true;
            for (Fixed k : kids) {
                ok &= hiddenWhenEnclosed(k, unit) && java.util.Arrays.equals(k.layers, kids[0].layers);
            }
            hidden = ok ? kids[0].layers : null;
        }
        this.hiddenLayers = hidden;
    }

    boolean farSkip() {
        byte v = farSkip;
        if (v < 0) {
            v = (byte) (computeFarSkip() ? 1 : 0);
            farSkip = v;
        }
        return v == 1;
    }

    private boolean computeFarSkip() {
        if (!model || blockEntity || canOcclude || solid != SOLID_NO) {
            return false;
        }
        Block b = state.getBlock();
        if (b instanceof net.minecraft.world.level.block.BaseRailBlock || b instanceof net.minecraft.world.level.block.RedStoneWireBlock
                || b instanceof net.minecraft.world.level.block.TripWireBlock || b instanceof net.minecraft.world.level.block.TripWireHookBlock) {
            return false; // thin built structures, not plants: a rail line or a redstone line stays visible at any distance
        }
        try {
            if (state.getLightEmission(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) != 0
                    || !state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty()) {
                return false;
            }
        } catch (Throwable t) {
            return false; // a block that needs a real level for its shape: keep it
        }
        Fixed f = one != null ? one : kids != null ? kids[0] : null;
        RenderType[] layers;
        if (f != null) {
            layers = f.layers;
        } else {
            try {
                layers = baked.getRenderTypes(state, RandomSource.create(42L), ModelData.EMPTY).asList().toArray(new RenderType[0]);
            } catch (Throwable t) {
                return false;
            }
        }
        if (layers.length == 0) {
            return false;
        }
        for (RenderType rt : layers) {
            if (rt != RenderType.cutout() && rt != RenderType.cutoutMipped()) {
                return false;
            }
        }
        int quads = 0;
        if (f != null) {
            for (List<BakedQuad>[] q : f.quads) {
                for (List<BakedQuad> l : q) {
                    quads += l.size();
                }
            }
        }
        farLayer = ee.vance.antimatter.terrain.FarTerrain.layer(layers[0]);
        farQuads = quads;
        return true;
    }

    private static boolean hiddenWhenEnclosed(Fixed f, int unitFaces) {
        for (List<BakedQuad>[] q : f.quads) {
            if (!q[6].isEmpty()) {
                return false;
            }
            for (int d = 0; d < 6; d++) {
                if (!q[d].isEmpty() && (unitFaces >> d & 1) == 0) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Render types and, per render type, the quads of a model whose output depends on the state only. */
    static final class Fixed {
        final RenderType[] layers;
        /** [layer][0..5 by Direction ordinal, 6 = unculled]. */
        final List<BakedQuad>[][] quads;
        final boolean plain;

        /** An exact SimpleBakedModel: one quad list per side whatever the render type. */
        @SuppressWarnings("unchecked")
        Fixed(BlockState s, BakedModel bm) {
            RandomSource r = RandomSource.create(42L);
            ChunkRenderTypeSet set = bm.getRenderTypes(s, r, ModelData.EMPTY);
            layers = set.asList().toArray(new RenderType[0]);
            List<BakedQuad>[] q = new List[7];
            for (Direction d : Direction.values()) {
                q[d.ordinal()] = bm.getQuads(s, d, r, ModelData.EMPTY, null);
            }
            q[6] = bm.getQuads(s, null, r, ModelData.EMPTY, null);
            quads = new List[layers.length][];
            java.util.Arrays.fill(quads, q);
            plain = plain(q);
        }

        /**
         * A MultiPartBakedModel whose parts are exact SimpleBakedModels: render types are the union of the matched
         * parts' types, the quads for one type are the matched parts that use that type, in part order (NeoForge's
         * MultiPartBakedModel.getQuads; the random it draws is never read by a simple part).
         */
        @SuppressWarnings("unchecked")
        Fixed(BlockState s, List<BakedModel> parts) {
            RandomSource r = RandomSource.create(42L);
            List<ChunkRenderTypeSet> sets = new java.util.ArrayList<>();
            for (BakedModel p : parts) {
                sets.add(p.getRenderTypes(s, r, ModelData.EMPTY));
            }
            layers = ChunkRenderTypeSet.union(sets).asList().toArray(new RenderType[0]);
            quads = new List[layers.length][];
            boolean pl = true;
            for (int li = 0; li < layers.length; li++) {
                List<BakedQuad>[] q = new List[7];
                for (int d = 0; d < 7; d++) {
                    Direction dir = d == 6 ? null : Direction.values()[d];
                    List<BakedQuad> all = new java.util.ArrayList<>();
                    for (int pi = 0; pi < parts.size(); pi++) {
                        if (sets.get(pi).contains(layers[li])) {
                            all.addAll(parts.get(pi).getQuads(s, dir, r, ModelData.EMPTY, layers[li]));
                        }
                    }
                    q[d] = all.isEmpty() ? List.of() : List.copyOf(all);
                }
                quads[li] = q;
                pl &= plain(q);
            }
            plain = pl;
        }

        private static boolean plain(List<BakedQuad>[] q) {
            // a look at the quads' layout, not a draw (render.animTex would count a vertex read as one)
            ee.vance.antimatter.animtex.AnimTex.baking(true);
            try {
                for (List<BakedQuad> l : q) {
                    for (BakedQuad b : l) {
                        if (b.getVertices().length != 32) {
                            return false;
                        }
                    }
                }
                return true;
            } finally {
                ee.vance.antimatter.animtex.AnimTex.baking(false);
            }
        }
    }

    /**
     * The model WeightedBakedModel draws for this seed: setSeed, one nextLong, the same walk over the weights as
     * WeightedRandom.getWeightedItem. -1 when it draws nothing.
     */
    int pick(net.minecraft.world.level.levelgen.SingleThreadedRandomSource random, long seed) {
        return pick(random, seed, weights, totalWeight);
    }

    static int pick(net.minecraft.world.level.levelgen.SingleThreadedRandomSource random, long seed, int[] weights, int totalWeight) {
        // setSeed then nextLong of the game's linear congruential random, inline (no object state touched).
        long s = (seed ^ 25214903917L) & 281474976710655L;
        s = s * 25214903917L + 11L & 281474976710655L;
        int hi = (int) (s >> 16);
        s = s * 25214903917L + 11L & 281474976710655L;
        int lo = (int) (s >> 16);
        long next = ((long) hi << 32) + (long) lo;
        int idx = Math.abs((int) next) % totalWeight;
        for (int i = 0; i < weights.length; i++) {
            idx -= weights[i];
            if (idx < 0) {
                return i;
            }
        }
        return -1;
    }

    private static boolean inUnit(VoxelShape s) {
        for (Direction.Axis a : Direction.Axis.values()) {
            if (s.min(a) < 0.0 || s.max(a) > 1.0) {
                return false;
            }
        }
        return true;
    }

    /** Whether a block class overrides hidesNeighborFace (then it may depend on the level and is always asked). */
    private static final ClassValue<Boolean> HIDES = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            try {
                var m = type.getMethod("hidesNeighborFace", BlockGetter.class, BlockPos.class, BlockState.class, BlockState.class, Direction.class);
                return !m.getDeclaringClass().isInterface();
            } catch (Throwable t) {
                return true;
            }
        }
    };

    /** Whether a block class overrides BlockBehaviour.skipRendering (protected, so walk the class chain). */
    private static final ClassValue<Boolean> SKIPS = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            for (Class<?> c = type; c != null && c != net.minecraft.world.level.block.state.BlockBehaviour.class; c = c.getSuperclass()) {
                try {
                    c.getDeclaredMethod("skipRendering", BlockState.class, BlockState.class, Direction.class);
                    return true;
                } catch (NoSuchMethodException ignored) {
                    // not here, look further up
                } catch (Throwable t) {
                    return true;
                }
            }
            return false;
        }
    };

    /** Current generation, read once per compile by the hot loops. */
    static int generation() {
        return generation;
    }

    static StateInfo of(BlockState s, int g) {
        InfoHolder h = (InfoHolder) s;
        Object o = h.antimatter$meshInfo();
        if (o instanceof StateInfo si && si.gen == g) {
            return si;
        }
        StateInfo si = new StateInfo(s, g);
        h.antimatter$meshInfo(si);
        return si;
    }

    public static void invalidateAll() {
        generation++;
    }

    /** Sends a state to vanilla's per-block path for the rest of the session. Returns true if it was new. */
    static boolean deny(BlockState s) {
        if (DENIED.add(s)) {
            generation++;
            return true;
        }
        return false;
    }

    static int deniedCount() {
        return DENIED.size();
    }
}
