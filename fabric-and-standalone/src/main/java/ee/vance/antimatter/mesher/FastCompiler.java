package ee.vance.antimatter.mesher;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import ee.vance.antimatter.mixin.mesher.ModelBlockRendererAccess;
import it.unimi.dsi.fastutil.objects.Reference2ObjectArrayMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockColors;
import ee.vance.antimatter.terrain.ExtVertex;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.chunk.RenderChunkRegion;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.SingleThreadedRandomSource;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.ChunkRenderTypeSet;
import net.neoforged.neoforge.client.event.AddSectionGeometryEvent;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.common.util.TriState;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;

/**
 * A section compiler that produces exactly vanilla's {@link SectionCompiler.Results}: the same quads, bytes, order,
 * layers, sort state, visibility and block entities. Vanilla's algorithm is kept step by step (block order, model and
 * render type calls, face culling, smooth and flat lighting, NeoForge's hooks); what changes is how the inputs are read
 * and how much is recomputed:
 * <ul>
 *   <li>block states of the section and its shell are copied once into a flat array ({@link Snapshot});</li>
 *   <li>light, shade and AO edge flags are asked once per position per compile, not once per quad corner;</li>
 *   <li>air and other states with nothing to mesh cost one field read;</li>
 *   <li>face culling: a neighbour whose facing face is the full square hides a face without any call, other pairs of
 *       states with position-free shapes are remembered per thread;</li>
 *   <li>vanilla's SimpleBakedModel: quads, render types and AO mode are read once per state, culled faces skip the
 *       quad lookup and the random reseed;</li>
 *   <li>no object per quad or vertex: vertices go straight into the BufferBuilder's fast path.</li>
 * </ul>
 * States it does not know how to mesh exactly ({@link StateInfo#vanillaOnly}) go through vanilla's own per-block code in
 * the same place of the same buffer, so the output stays vanilla's.
 */
public final class FastCompiler {
    private static final Direction[] DIRS = Direction.values();
    private static final int NO_OVERLAY = 655360; // OverlayTexture.NO_OVERLAY

    final BlockRenderDispatcher blockRenderer;
    final BlockEntityRenderDispatcher beRenderer;
    final ModelBlockRenderer modelRenderer;
    final BlockColors blockColors;

    /** Per-thread scratch (worker threads are long-lived). */
    static final class Ctx {
        final Snapshot snap = new Snapshot();
        final Vis vis = new Vis();
        /** Layer buffers by NeoForge chunk layer id (a cache in front of the ordered map). */
        final BufferBuilder[] byLayer = new BufferBuilder[16];
        final SingleThreadedRandomSource random = new SingleThreadedRandomSource(0L);
        final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        final BlockPos.MutableBlockPos npos = new BlockPos.MutableBlockPos();
        /** New per compile, like vanilla's: a throwing block in vanilla's per-block path must not leave it pushed. */
        PoseStack poseStack = new PoseStack();
        final float[] shape = new float[12];
        final float[] br = new float[4];
        final int[] lm = new int[4];
        final float[] shades = new float[12];
        final long[] memo = new long[1 << 14];
        final Map<RenderType, BufferBuilder> layers = new Reference2ObjectArrayMap<>(8);
        SectionBufferBuilderPack pack;
        RenderChunkRegion region;
        boolean ambientOcclusion;
        // per block, emitVanilla only: the pose vanilla would pass to putQuadData
        PoseStack.Pose pose;
        // per block: last whole-face AO result still in br/lm (direction << 2 | boundary << 1 | shade), -1 none
        int aoKey;
        // per block: tint memo
        int tintIndex;
        int tint;
        // per block: translation (section-relative block position plus the block's random offset)
        float tx;
        float ty;
        float tz;
        final FluidMesher fluids = new FluidMesher();
        /** Biome blend samples shared by this compile's tints (LevelTint, ClientLevelTintMixin). */
        final LevelTint blend = new LevelTint();
        /** Shader pack's extended vertex: which block wrote each quad (null: not wanted). */
        ExtRecorder rec;
        /** While a moved block's copy is written: every layer the model asks for is this one (null otherwise). */
        RenderType redirect;
        /** terrain.farTerrain rules of this compile (FarTerrain.PLANTS, CAVES, MERGE), 0 for a full section. */
        int far;
        /** Quads left out in this compile by rule and layer (FarTerrain.RULES x FarTerrain.LAYERS). */
        final long[] farSaved = new long[ee.vance.antimatter.terrain.FarTerrain.RULES * ee.vance.antimatter.terrain.FarTerrain.LAYERS];
        int farPlants;
    }

    private static final ThreadLocal<Ctx> CTX = ThreadLocal.withInitial(Ctx::new);
    /** Block order of the game's own compile: true when ModernFix's chunk meshing iterator replaced betweenClosed. */
    static volatile boolean yMajorOrder;
    /** Other mods hook the quad output: quads go through vanilla's putQuadData (with a PoseStack built like vanilla's). */
    static volatile boolean emitVanilla;
    /** Other mods hook fluid rendering: fluid blocks go through vanilla's renderLiquid. */
    static volatile boolean fluidsVanilla;
    /** Other mods hook face culling or opacity: every face test is Block.shouldRenderFace, every opacity test isSolidRender. */
    static volatile boolean cullVanilla;

    /** Vanilla's compiler this one stands in for (its dispatchers, and its handleBlockEntity through an invoker). */
    final SectionCompiler owner;

    public FastCompiler(SectionCompiler owner) {
        this.owner = owner;
        var acc = (ee.vance.antimatter.mixin.mesher.SectionCompilerAccess) owner;
        this.blockRenderer = acc.antimatter$blockRenderer();
        this.beRenderer = acc.antimatter$blockEntityRenderer();
        this.modelRenderer = blockRenderer.getModelRenderer();
        this.blockColors = ((ModelBlockRendererAccess) modelRenderer).antimatter$blockColors();
    }

    /** This thread's last compile read a block state that no matching verification has covered yet. */
    static boolean lastUnchecked() {
        return CTX.get().snap.unchecked;
    }

    /** This thread's last compile matched vanilla: every state it read counts as verified from now on. */
    static void markChecked() {
        CTX.get().snap.markChecked();
    }

    public SectionCompiler.Results compile(SectionPos sectionPos, RenderChunkRegion region, VertexSorting sorting, SectionBufferBuilderPack pack,
                                           List<AddSectionGeometryEvent.AdditionalSectionRenderer> additionalRenderers) {
        return compile(sectionPos, region, sorting, pack, additionalRenderers, 0);
    }

    /**
     * {@code far}: terrain.farTerrain rules for a section beyond the far distance (0: vanilla's exact output). Plants
     * leaves out small decorative blocks, caves leaves out faces toward dark air, merge draws solid quads with flat
     * light and the first model variant so the solid layer's face merge can join them.
     */
    public SectionCompiler.Results compile(SectionPos sectionPos, RenderChunkRegion region, VertexSorting sorting, SectionBufferBuilderPack pack,
                                           List<AddSectionGeometryEvent.AdditionalSectionRenderer> additionalRenderers, int far) {
        Ctx c = CTX.get();
        c.far = far;
        if (c.far != 0) {
            java.util.Arrays.fill(c.farSaved, 0L);
            c.farPlants = 0;
        }
        SectionCompiler.Results results = new SectionCompiler.Results();
        Vis visgraph = c.vis;
        visgraph.clear();
        c.layers.clear();
        java.util.Arrays.fill(c.byLayer, null);
        c.pack = pack;
        c.region = region;
        c.poseStack = new PoseStack();
        ExtRecorder rec = ExtRecorder.begin();
        c.rec = rec;
        c.ambientOcclusion = Minecraft.useAmbientOcclusion();
        for (Direction d : DIRS) {
            c.shades[d.ordinal()] = region.getShade(d, false);
            c.shades[6 + d.ordinal()] = region.getShade(d, true);
        }
        Snapshot snap = c.snap;
        int gen = StateInfo.generation();
        snap.load(region, sectionPos, gen);
        boolean tinted = c.blend.begin(sectionPos.minBlockX(), sectionPos.minBlockY(), sectionPos.minBlockZ());
        ModelBlockRenderer.enableCaching();
        try {
            BlockState[] states = snap.states;
            BlockPos.MutableBlockPos pos = c.pos;
            int ox = snap.ox;
            int oy = snap.oy;
            int oz = snap.oz;
            boolean yMajor = yMajorOrder;
            StateInfo[] infos = snap.infos;
            for (int outer = 0; outer < 16; outer++) {
                for (int mid = 0; mid < 16; mid++) {
                    // vanilla: x, then y, then z (BlockPos.betweenClosed); with ModernFix's chunk meshing: x, then z, then y
                    int y = yMajor ? outer : mid;
                    int z = yMajor ? mid : outer;
                    int row = Snapshot.idx(0, y, z);
                    for (int x = 0; x < 16; x++) {
                        int self = row + x;
                        BlockState state = states[self];
                        StateInfo si = infos[self];
                        if (si.skip && (!cullVanilla || state.isAir())) {
                            continue;
                        }
                        if (si.loaderOnly) {
                            throw Mesher.HandOver.NOW;
                        }
                        pos.set(ox + x, oy + y, oz + z);
                        if (cullVanilla ? state.isSolidRender(region, pos)
                                : si.solid == StateInfo.SOLID_YES || (si.solid == StateInfo.SOLID_ASK && state.isSolidRender(region, pos))) {
                            visgraph.setOpaque(x, y, z);
                        }
                        if (si.blockEntity) {
                            BlockEntity be = region.getBlockEntity(pos);
                            if (be != null) {
                                ((ee.vance.antimatter.mixin.mesher.SectionCompilerAccess) owner).antimatter$handleBlockEntity(results, be);
                            }
                        }
                        if (rec != null) {
                            rec.snap();
                        }
                        if (si.fluid) {
                            FluidState fs = state.getFluidState();
                            RenderType rt = ItemBlockRenderTypes.getRenderLayer(fs);
                            BufferBuilder bb = layer(c, rt);
                            if (si.vanillaOnly || fluidsVanilla) {
                                blockRenderer.renderLiquid(pos, region, bb, state, fs);
                            } else {
                                c.fluids.render(this, c, self, pos, bb, state, fs);
                            }
                            if (rec != null) {
                                rec.commit(x, y, z, state, true, region, pos);
                            }
                        }
                        if (si.model && (c.far & ee.vance.antimatter.terrain.FarTerrain.PLANTS) != 0 && si.farSkip()) {
                            // far: a small decorative block (no collision, no occlusion, no light) is left out whole
                            c.farPlants++;
                            c.farSaved[ee.vance.antimatter.terrain.FarTerrain.slot(0, si.farLayer)] += si.farQuads;
                        } else if (si.model) {
                            if (si.vanillaOnly) {
                                vanillaBlock(c, state, pos, x, y, z);
                            } else {
                                block(c, state, si, self, pos, x, y, z);
                            }
                            if (rec != null) {
                                RenderType moved = rec.movedLayer(state);
                                if (rec.commit(x, y, z, state, false, region, pos, moved != null ? ExtVertex.MOVED : 0) && moved != null) {
                                    // the pack draws this block in another layer: the same quads again, as a copy there
                                    rec.snap();
                                    c.redirect = moved;
                                    try {
                                        if (si.vanillaOnly) {
                                            vanillaBlock(c, state, pos, x, y, z);
                                        } else {
                                            block(c, state, si, self, pos, x, y, z);
                                        }
                                    } finally {
                                        c.redirect = null;
                                    }
                                    rec.commit(x, y, z, state, false, region, pos, ExtVertex.MOVED_COPY);
                                }
                            }
                        }
                    }
                }
            }
            net.neoforged.neoforge.client.ClientHooks.addAdditionalGeometry(additionalRenderers, type -> layer(c, type), region, c.poseStack);
            for (Map.Entry<RenderType, BufferBuilder> entry : c.layers.entrySet()) {
                RenderType rt = entry.getKey();
                MeshData meshdata = entry.getValue().build();
                if (rec != null) {
                    rec.attach(entry.getValue(), meshdata);
                }
                if (meshdata != null) {
                    if (c.far != 0) {
                        ee.vance.antimatter.terrain.FarTerrain.emitted(rt, meshdata.drawState().vertexCount() / 4);
                    }
                    if (rt == RenderType.translucent()) {
                        results.transparencyState = meshdata.sortQuads(pack.buffer(RenderType.translucent()), sorting);
                    }
                    results.renderedLayers.put(rt, meshdata);
                }
            }
        } catch (Throwable t) {
            results.release();
            throw t;
        } finally {
            if (tinted) {
                c.blend.end();
            }
            if (rec != null) {
                ExtRecorder.end();
                c.rec = null;
            }
            ModelBlockRenderer.clearCache();
            c.layers.clear();
            java.util.Arrays.fill(c.byLayer, null);
            c.pack = null;
            c.region = null;
            snap.region = null;
        }
        if (c.far != 0) {
            ee.vance.antimatter.terrain.FarTerrain.compiled(c.farSaved, c.farPlants);
        }
        results.visibilitySet = visgraph.resolve();
        return results;
    }

    private static BufferBuilder layer(Ctx c, RenderType rt) {
        if (c.redirect != null) {
            rt = c.redirect;
        }
        int id = rt.antimatter$getChunkLayerId();
        if (id >= 0 && id < c.byLayer.length) {
            BufferBuilder bb = c.byLayer[id];
            if (bb != null) {
                return bb;
            }
        }
        BufferBuilder bb = c.layers.get(rt);
        if (bb == null) {
            ByteBufferBuilder bytes = c.pack.buffer(rt);
            bb = new BufferBuilder(bytes, VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK);
            c.layers.put(rt, bb);
            if (c.rec != null) {
                c.rec.track(bb);
            }
        }
        if (id >= 0 && id < c.byLayer.length) {
            c.byLayer[id] = bb;
        }
        return bb;
    }

    /** Vanilla's per-block code, unchanged (states the fast path does not handle). */
    private void vanillaBlock(Ctx c, BlockState state, BlockPos pos, int x, int y, int z) {
        RenderChunkRegion region = c.region;
        BakedModel model = blockRenderer.getBlockModel(state);
        ModelData data = region.getModelData(pos);
        data = model.getModelData(region, pos, state, data);
        c.random.setSeed(state.getSeed(pos));
        PoseStack ps = c.poseStack;
        for (RenderType rt : model.getRenderTypes(state, c.random, data)) {
            BufferBuilder bb = layer(c, rt);
            ps.pushPose();
            ps.translate((float) x, (float) y, (float) z);
            blockRenderer.renderBatched(state, pos, region, ps, bb, true, c.random, data, rt);
            ps.popPose();
        }
    }

    /** SectionCompiler's model branch plus BlockRenderDispatcher.renderBatched and ModelBlockRenderer.tesselateBlock. */
    private void block(Ctx c, BlockState state, StateInfo si, int self, BlockPos pos, int x, int y, int z) {
        RenderChunkRegion region = c.region;
        RenderType[] hidden = si.hiddenLayers;
        if (hidden != null && !cullVanilla && enclosed(c.snap.infos, self)) {
            // Every face is culled by a full neighbour face and nothing is unculled: vanilla emits nothing, but it
            // still opens the layer buffers (their order decides the order of the result's layers).
            for (RenderType rt : hidden) {
                layer(c, rt);
            }
            return;
        }
        if (si.simple) {
            StateInfo.Fixed f = si.one;
            for (int li = 0; li < f.layers.length; li++) {
                BufferBuilder bb = layer(c, f.layers[li]);
                tesselate(c, state, si, si.baked, self, pos, x, y, z, bb, ModelData.EMPTY, f.layers[li], 0L, si.ao, f.quads[li]);
            }
            return;
        }
        if (si.weighted) {
            // The same model is drawn for getRenderTypes and every getQuads: each starts from setSeed(seed).
            // far merge: the first variant everywhere, so neighbouring faces can join into one quad
            int k = (c.far & ee.vance.antimatter.terrain.FarTerrain.MERGE) != 0 ? 0 : si.pick(c.random, state.getSeed(pos));
            if (k < 0) {
                return;
            }
            StateInfo.Fixed f = si.kids[k];
            for (int li = 0; li < f.layers.length; li++) {
                BufferBuilder bb = layer(c, f.layers[li]);
                tesselate(c, state, si, si.baked, self, pos, x, y, z, bb, ModelData.EMPTY, f.layers[li], 0L, si.ao, f.quads[li]);
            }
            return;
        }
        BakedModel model = si.baked;
        ModelData data = region.getModelData(pos);
        data = model.getModelData(region, pos, state, data);
        long seed = state.getSeed(pos);
        c.random.setSeed(seed);
        ChunkRenderTypeSet set = model.getRenderTypes(state, c.random, data);
        for (RenderType rt : set) {
            BufferBuilder bb = layer(c, rt);
            // renderBatched asks the seed again: Block.getSeed is a pure function of state and position.
            tesselate(c, state, si, model, self, pos, x, y, z, bb, data, rt, seed, null, null);
        }
    }

    /**
     * ModelBlockRenderer.tesselateBlock, tesselateWithAO and tesselateWithoutAO. {@code fixed} holds the quads of a
     * pure model (then no random reseed and no quad lookup for culled faces), null asks the model like vanilla.
     */
    private void tesselate(Ctx c, BlockState state, StateInfo si, BakedModel model, int self, BlockPos pos, int x, int y, int z,
                           BufferBuilder bb, ModelData data, RenderType rt, long seed, TriState aoMode, List<BakedQuad>[] fixed) {
        RenderChunkRegion region = c.region;
        boolean ao = c.ambientOcclusion && ((c.far & ee.vance.antimatter.terrain.FarTerrain.MERGE) == 0 || rt != RenderType.solid()) && switch (aoMode != null ? aoMode : model.useAmbientOcclusion(state, data, rt)) {
            case TRUE -> true;
            case DEFAULT -> state.getLightEmission(region, pos) == 0;
            case FALSE -> false;
        };
        // PoseStack: translate(section-relative) then translate(offset) on an identity matrix; JOML adds the floats.
        float tx = (float) x;
        float ty = (float) y;
        float tz = (float) z;
        if (si.hasOffset) {
            Vec3 off = state.getOffset(region, pos);
            tx = tx + (float) off.x;
            ty = ty + (float) off.y;
            tz = tz + (float) off.z;
        }
        c.tx = tx;
        c.ty = ty;
        c.tz = tz;
        if (emitVanilla) {
            // ModelBlockRenderer's pose for this block, built the way SectionCompiler and tesselateBlock build it.
            PoseStack ps = new PoseStack();
            ps.translate((float) x, (float) y, (float) z);
            if (si.hasOffset) {
                Vec3 off = state.getOffset(region, pos);
                ps.translate(off.x, off.y, off.z);
            } else {
                ps.translate(Vec3.ZERO.x, Vec3.ZERO.y, Vec3.ZERO.z);
            }
            c.pose = ps.last();
        }
        c.tintIndex = Integer.MIN_VALUE;
        c.aoKey = -1;
        Snapshot snap = c.snap;
        for (Direction dir : DIRS) {
            int d = dir.ordinal();
            List<BakedQuad> quads;
            if (fixed != null) {
                quads = fixed[d];
            } else {
                c.random.setSeed(seed);
                quads = model.getQuads(state, dir, c.random, data, rt);
            }
            if (quads.isEmpty() || !faceVisible(c, state, si, self, pos, dir)) {
                continue;
            }
            if ((c.far & ee.vance.antimatter.terrain.FarTerrain.CAVES) != 0 && dark(snap, self + Snapshot.OFF[d])) {
                // far: a face toward air that neither the sky nor a block lights is seen only from inside a cave
                c.farSaved[ee.vance.antimatter.terrain.FarTerrain.slot(1, ee.vance.antimatter.terrain.FarTerrain.layer(rt))] += quads.size();
                continue;
            }
            if (ao) {
                quadsAO(c, state, self, pos, bb, quads);
            } else {
                int n = self + Snapshot.OFF[d];
                int light = snap.lightWith(state, n);
                quadsFlat(c, state, self, pos, bb, quads, light, false);
            }
        }
        List<BakedQuad> quads;
        if (fixed != null) {
            quads = fixed[6];
        } else {
            c.random.setSeed(seed);
            quads = model.getQuads(state, null, c.random, data, rt);
        }
        if (!quads.isEmpty()) {
            if (ao) {
                quadsAO(c, state, self, pos, bb, quads);
            } else {
                quadsFlat(c, state, self, pos, bb, quads, -1, true);
            }
        }
    }

    // ---------------------------------------------------------------- face culling

    /** Air with sky light 0 and block light 0 (terrain.farTerrain's cave rule). */
    private static boolean dark(Snapshot snap, int n) {
        return snap.states[n].isAir() && snap.rawLight(n) == 0;
    }

    /** All six neighbours show this block a full face. */
    private static boolean enclosed(StateInfo[] infos, int self) {
        for (int d = 0; d < 6; d++) {
            if ((infos[self + Snapshot.OFF[d]].fullFaces >> (d ^ 1) & 1) == 0) {
                return false;
            }
        }
        return true;
    }

    /** Block.shouldRenderFace(state, region, pos, dir, pos + dir), with exact shortcuts. */
    private static boolean faceVisible(Ctx c, BlockState state, StateInfo si, int self, BlockPos pos, Direction dir) {
        if (cullVanilla || si.checkLeaves) {
            return Block.shouldRenderFace(state, c.region, pos, dir, c.npos.setWithOffset(pos, dir));
        }
        int d = dir.ordinal();
        StateInfo ni = c.snap.infos[self + Snapshot.OFF[d]];
        int od = d ^ 1;
        // The neighbour's face is the full square and ours is a non-empty face inside the unit cube: ONLY_FIRST is
        // empty, so vanilla returns false whatever skipRendering or hidesNeighborFace say.
        if ((ni.fullFaces >> od & 1) != 0 && (si.unitFaces >> d & 1) != 0) {
            return false;
        }
        // A neighbour that cannot occlude and does not hide faces, next to a block that never skips faces: vanilla's
        // three tests all fall through to "render".
        if (!ni.canOcclude && !ni.hidesNeighbors && !si.skipsFaces) {
            return true;
        }
        BlockPos.MutableBlockPos npos = c.npos;
        npos.setWithOffset(pos, dir);
        if (!ni.hidesNeighbors && (!ni.canOcclude || (si.pureFaces && ni.pureFaces))) {
            long key = ((long) si.id << 32) | ((long) ni.id << 3) | d;
            long[] memo = c.memo;
            int mask = memo.length - 1;
            int h = (int) mix(key) & mask;
            for (int probe = 0; probe < 8; probe++) {
                long e = memo[(h + probe) & mask];
                if (e == 0L) {
                    break;
                }
                if ((e >>> 1) == key) {
                    return (e & 1L) != 0;
                }
            }
            boolean v = Block.shouldRenderFace(state, c.region, pos, dir, npos);
            int slot = h;
            for (int probe = 0; probe < 8; probe++) {
                int s = (h + probe) & mask;
                if (memo[s] == 0L) {
                    slot = s;
                    break;
                }
            }
            memo[slot] = key << 1 | (v ? 1L : 0L);
            return v;
        }
        return Block.shouldRenderFace(state, c.region, pos, dir, npos);
    }

    private static long mix(long z) {
        z = (z ^ (z >>> 33)) * 0xff51afd7ed558ccdL;
        z = (z ^ (z >>> 33)) * 0xc4ceb9fe1a85ec53L;
        return z ^ (z >>> 33);
    }

    // ---------------------------------------------------------------- flat lighting

    /** renderModelFaceFlat. */
    private void quadsFlat(Ctx c, BlockState state, int self, BlockPos pos, BufferBuilder bb, List<BakedQuad> quads, int light, boolean repack) {
        Snapshot snap = c.snap;
        for (int qi = 0, qn = quads.size(); qi < qn; qi++) {
            BakedQuad quad = quads.get(qi);
            Direction qd = quad.getDirection();
            if (repack) {
                int flags = shapeFlags(c, state, pos, quad.getVertices(), qd, null);
                int at = (flags & 1) != 0 ? self + Snapshot.OFF[qd.ordinal()] : self;
                light = snap.lightWith(state, at);
            }
            float f = c.shades[(quad.isShade() ? 6 : 0) + qd.ordinal()];
            putQuad(c, state, pos, bb, quad, f, f, f, f, light, light, light, light);
        }
    }

    // ---------------------------------------------------------------- smooth lighting

    /** renderModelFaceAO. */
    private void quadsAO(Ctx c, BlockState state, int self, BlockPos pos, BufferBuilder bb, List<BakedQuad> quads) {
        float[] shape = c.shape;
        float[] br = c.br;
        int[] lm = c.lm;
        Snapshot snap = c.snap;
        for (int qi = 0, qn = quads.size(); qi < qn; qi++) {
            BakedQuad quad = quads.get(qi);
            Direction qd = quad.getDirection();
            int flags = shapeFlags(c, state, pos, quad.getVertices(), qd, shape);
            if (!quad.antimatter$hasAmbientOcclusion()) {
                // ClientHooks.calculateFaceWithoutAO
                float f = c.shades[(quad.isShade() ? 6 : 0) + qd.ordinal()];
                br[0] = br[1] = br[2] = br[3] = f;
                int at = (flags & 1) != 0 ? self + Snapshot.OFF[qd.ordinal()] : self;
                int l = snap.lightWith(state, at);
                lm[0] = lm[1] = lm[2] = lm[3] = l;
                c.aoKey = -1;
            } else if ((flags & 2) == 0) {
                // A whole face: the result depends on direction, boundary flag and shade flag only.
                int key = qd.ordinal() << 2 | (flags & 1) << 1 | (quad.isShade() ? 1 : 0);
                if (key != c.aoKey) {
                    ao(c, self, qd, shape, (flags & 1) != 0, false, quad.isShade());
                    c.aoKey = key;
                }
            } else {
                ao(c, self, qd, shape, (flags & 1) != 0, true, quad.isShade());
                c.aoKey = -1;
            }
            putQuad(c, state, pos, bb, quad, br[0], br[1], br[2], br[3], lm[0], lm[1], lm[2], lm[3]);
        }
    }

    /** calculateShape: fills shape (if not null), returns bit 1 = face on the block boundary, bit 2 = partial face. */
    private static int shapeFlags(Ctx c, BlockState state, BlockPos pos, int[] v, Direction dir, float[] shape) {
        float f = 32.0F;
        float f1 = 32.0F;
        float f2 = 32.0F;
        float f3 = -32.0F;
        float f4 = -32.0F;
        float f5 = -32.0F;
        for (int i = 0; i < 4; i++) {
            float f6 = Float.intBitsToFloat(v[i * 8]);
            float f7 = Float.intBitsToFloat(v[i * 8 + 1]);
            float f8 = Float.intBitsToFloat(v[i * 8 + 2]);
            f = Math.min(f, f6);
            f1 = Math.min(f1, f7);
            f2 = Math.min(f2, f8);
            f3 = Math.max(f3, f6);
            f4 = Math.max(f4, f7);
            f5 = Math.max(f5, f8);
        }
        if (shape != null) {
            shape[4] = f;           // WEST
            shape[5] = f3;          // EAST
            shape[0] = f1;          // DOWN
            shape[1] = f4;          // UP
            shape[2] = f2;          // NORTH
            shape[3] = f5;          // SOUTH
            shape[10] = 1.0F - f;
            shape[11] = 1.0F - f3;
            shape[6] = 1.0F - f1;
            shape[7] = 1.0F - f4;
            shape[8] = 1.0F - f2;
            shape[9] = 1.0F - f5;
        }
        boolean partial;
        boolean cubic;
        RenderChunkRegion level = c.region;
        switch (dir) {
            case DOWN -> {
                partial = f >= 1.0E-4F || f2 >= 1.0E-4F || f3 <= 0.9999F || f5 <= 0.9999F;
                cubic = f1 == f4 && (f1 < 1.0E-4F || state.isCollisionShapeFullBlock(level, pos));
            }
            case UP -> {
                partial = f >= 1.0E-4F || f2 >= 1.0E-4F || f3 <= 0.9999F || f5 <= 0.9999F;
                cubic = f1 == f4 && (f4 > 0.9999F || state.isCollisionShapeFullBlock(level, pos));
            }
            case NORTH -> {
                partial = f >= 1.0E-4F || f1 >= 1.0E-4F || f3 <= 0.9999F || f4 <= 0.9999F;
                cubic = f2 == f5 && (f2 < 1.0E-4F || state.isCollisionShapeFullBlock(level, pos));
            }
            case SOUTH -> {
                partial = f >= 1.0E-4F || f1 >= 1.0E-4F || f3 <= 0.9999F || f4 <= 0.9999F;
                cubic = f2 == f5 && (f5 > 0.9999F || state.isCollisionShapeFullBlock(level, pos));
            }
            case WEST -> {
                partial = f1 >= 1.0E-4F || f2 >= 1.0E-4F || f4 <= 0.9999F || f5 <= 0.9999F;
                cubic = f == f3 && (f < 1.0E-4F || state.isCollisionShapeFullBlock(level, pos));
            }
            default -> {
                partial = f1 >= 1.0E-4F || f2 >= 1.0E-4F || f4 <= 0.9999F || f5 <= 0.9999F;
                cubic = f == f3 && (f3 > 0.9999F || state.isCollisionShapeFullBlock(level, pos));
            }
        }
        return (cubic ? 1 : 0) | (partial ? 2 : 0);
    }

    /** ModelBlockRenderer.AmbientOcclusionFace.calculate (corners as Seam.CORNERS_BEYOND says), on the snapshot. */
    private static void ao(Ctx c, int self, Direction dir, float[] shape, boolean cubic, boolean partial, boolean shadeFlag) {
        Snapshot s = c.snap;
        int d = dir.ordinal();
        Adj a = ADJ[d];
        int base = cubic ? self + Snapshot.OFF[d] : self;
        int p0 = base + a.c0;
        int p1 = base + a.c1;
        int p2 = base + a.c2;
        int p3 = base + a.c3;
        int i = s.light(p0);
        float f = s.shade(p0);
        int j = s.light(p1);
        float f1 = s.shade(p1);
        int k = s.light(p2);
        float f2 = s.shade(p2);
        int l = s.light(p3);
        float f3 = s.shade(p3);
        boolean beyond = ee.vance.antimatter.platform.Seam.CORNERS_BEYOND;
        boolean flag = beyond ? s.openBeyond(p0, d) : s.open(p0);
        boolean flag1 = beyond ? s.openBeyond(p1, d) : s.open(p1);
        boolean flag2 = beyond ? s.openBeyond(p2, d) : s.open(p2);
        boolean flag3 = beyond ? s.openBeyond(p3, d) : s.open(p3);
        float f4;
        int i1;
        if (!flag2 && !flag) {
            f4 = f;
            i1 = i;
        } else {
            int q = p0 + a.c2;
            f4 = s.shade(q);
            i1 = s.light(q);
        }
        float f5;
        int j1;
        if (!flag3 && !flag) {
            f5 = f;
            j1 = i;
        } else {
            int q = p0 + a.c3;
            f5 = s.shade(q);
            j1 = s.light(q);
        }
        float f6;
        int k1;
        if (!flag2 && !flag1) {
            f6 = beyond ? f : f1; // the same bug report: the first corner stands in for the second
            k1 = beyond ? i : j;
        } else {
            int q = p1 + a.c2;
            f6 = s.shade(q);
            k1 = s.light(q);
        }
        float f7;
        int l1;
        if (!flag3 && !flag1) {
            f7 = beyond ? f : f1;
            l1 = beyond ? i : j;
        } else {
            int q = p1 + a.c3;
            f7 = s.shade(q);
            l1 = s.light(q);
        }
        int i3 = s.light(self);
        int n = self + Snapshot.OFF[d];
        if (cubic || !s.solid(n)) {
            i3 = s.light(n);
        }
        float f8 = cubic ? s.shade(base) : s.shade(self);
        float[] br = c.br;
        int[] lm = c.lm;
        if (partial && a.nonCubic) {
            float f29 = (f3 + f + f5 + f8) * 0.25F;
            float f31 = (f2 + f + f4 + f8) * 0.25F;
            float f32 = (f2 + f1 + f6 + f8) * 0.25F;
            float f33 = (f3 + f1 + f7 + f8) * 0.25F;
            int[] w = a.w0;
            float f13 = shape[w[0]] * shape[w[1]];
            float f14 = shape[w[2]] * shape[w[3]];
            float f15 = shape[w[4]] * shape[w[5]];
            float f16 = shape[w[6]] * shape[w[7]];
            w = a.w1;
            float f17 = shape[w[0]] * shape[w[1]];
            float f18 = shape[w[2]] * shape[w[3]];
            float f19 = shape[w[4]] * shape[w[5]];
            float f20 = shape[w[6]] * shape[w[7]];
            w = a.w2;
            float f21 = shape[w[0]] * shape[w[1]];
            float f22 = shape[w[2]] * shape[w[3]];
            float f23 = shape[w[4]] * shape[w[5]];
            float f24 = shape[w[6]] * shape[w[7]];
            w = a.w3;
            float f25 = shape[w[0]] * shape[w[1]];
            float f26 = shape[w[2]] * shape[w[3]];
            float f27 = shape[w[4]] * shape[w[5]];
            float f28 = shape[w[6]] * shape[w[7]];
            br[a.r0] = f29 * f13 + f31 * f14 + f32 * f15 + f33 * f16;
            br[a.r1] = f29 * f17 + f31 * f18 + f32 * f19 + f33 * f20;
            br[a.r2] = f29 * f21 + f31 * f22 + f32 * f23 + f33 * f24;
            br[a.r3] = f29 * f25 + f31 * f26 + f32 * f27 + f33 * f28;
            int i2 = blend(l, i, j1, i3);
            int j2 = blend(k, i, i1, i3);
            int k2 = blend(k, j, k1, i3);
            int l2 = blend(l, j, l1, i3);
            lm[a.r0] = blend(i2, j2, k2, l2, f13, f14, f15, f16);
            lm[a.r1] = blend(i2, j2, k2, l2, f17, f18, f19, f20);
            lm[a.r2] = blend(i2, j2, k2, l2, f21, f22, f23, f24);
            lm[a.r3] = blend(i2, j2, k2, l2, f25, f26, f27, f28);
        } else {
            float f9 = (f3 + f + f5 + f8) * 0.25F;
            float f10 = (f2 + f + f4 + f8) * 0.25F;
            float f11 = (f2 + f1 + f6 + f8) * 0.25F;
            float f12 = (f3 + f1 + f7 + f8) * 0.25F;
            lm[a.r0] = blend(l, i, j1, i3);
            lm[a.r1] = blend(k, i, i1, i3);
            lm[a.r2] = blend(k, j, k1, i3);
            lm[a.r3] = blend(l, j, l1, i3);
            br[a.r0] = f9;
            br[a.r1] = f10;
            br[a.r2] = f11;
            br[a.r3] = f12;
        }
        float f30 = c.shades[(shadeFlag ? 6 : 0) + d];
        for (int j3 = 0; j3 < 4; j3++) {
            br[j3] = br[j3] * f30;
        }
    }

    private static int blend(int c0, int c1, int c2, int c3) {
        if (c0 == 0) {
            c0 = c3;
        }
        if (c1 == 0) {
            c1 = c3;
        }
        if (c2 == 0) {
            c2 = c3;
        }
        return c0 + c1 + c2 + c3 >> 2 & 16711935;
    }

    private static int blend(int b0, int b1, int b2, int b3, float w0, float w1, float w2, float w3) {
        int i = (int) ((float) (b0 >> 16 & 0xFF) * w0 + (float) (b1 >> 16 & 0xFF) * w1 + (float) (b2 >> 16 & 0xFF) * w2 + (float) (b3 >> 16 & 0xFF) * w3) & 0xFF;
        int j = (int) ((float) (b0 & 0xFF) * w0 + (float) (b1 & 0xFF) * w1 + (float) (b2 & 0xFF) * w2 + (float) (b3 & 0xFF) * w3) & 0xFF;
        return i << 16 | j;
    }

    // ---------------------------------------------------------------- vertices

    /** putQuadData + VertexConsumer.putBulkData(readAlpha = true) + IVertexConsumerExtension, for a translation-only pose. */
    private void putQuad(Ctx c, BlockState state, BlockPos pos, BufferBuilder bb, BakedQuad quad,
                         float b0, float b1, float b2, float b3, int l0, int l1, int l2, int l3) {
        if (emitVanilla) {
            ((ModelBlockRendererAccess) modelRenderer).antimatter$putQuadData(c.region, state, pos, bb, c.pose, quad, b0, b1, b2, b3, l0, l1, l2, l3, NO_OVERLAY);
            return;
        }
        quad = ee.vance.antimatter.terrain.LeafCulling.surface(c.region, state, pos, quad);
        float red;
        float green;
        float blue;
        if (quad.isTinted()) {
            int ti = quad.getTintIndex();
            int col;
            if (ti == c.tintIndex) {
                col = c.tint;
            } else {
                col = blockColors.getColor(state, c.region, pos, ti);
                c.tintIndex = ti;
                c.tint = col;
            }
            red = (float) (col >> 16 & 0xFF) / 255.0F;
            green = (float) (col >> 8 & 0xFF) / 255.0F;
            blue = (float) (col & 0xFF) / 255.0F;
        } else {
            red = 1.0F;
            green = 1.0F;
            blue = 1.0F;
        }
        int[] v = quad.getVertices();
        if (v.length != 32) {
            throw new IllegalStateException("quad with " + v.length + " ints");
        }
        var normal = quad.getDirection().getNormal();
        float nx = (float) normal.getX();
        float ny = (float) normal.getY();
        float nz = (float) normal.getZ();
        float tx = c.tx;
        float ty = c.ty;
        float tz = c.tz;
        var acc = (ee.vance.antimatter.mixin.mesher.MesherBufferBuilderAccess) bb;
        // One reservation for the whole quad, the same bytes BufferBuilder's fast path writes per vertex (it never
        // writes the padding byte 31 either); then the builder's own count and last-vertex pointer, as four
        // addVertex calls leave them. Only when the builder is in the state its fast path expects.
        boolean raw = RAW_OK && acc.antimatter$building() && acc.antimatter$elementsToFill() == 0;
        long base = raw ? acc.antimatter$buffer().reserve(128) : 0L;
        for (int l = 0; l < 4; l++) {
            int o = l * 8;
            float b = l == 0 ? b0 : l == 1 ? b1 : l == 2 ? b2 : b3;
            int packed = l == 0 ? l0 : l == 1 ? l1 : l == 2 ? l2 : l3;
            int col = v[o + 3];
            float r = (float) (col & 255) * b * red;
            float g = (float) (col >> 8 & 255) * b * green;
            float bl = (float) (col >> 16 & 255) * b * blue;
            int alpha = ee.vance.antimatter.platform.Seam.MODEL_LIGHT ? (int) ((1.0F * (float) (col >>> 24) / 255.0F) * 255) : 255;
            int argb = alpha << 24 | (int) r << 16 | (int) g << 8 | (int) bl;
            int uv2 = ee.vance.antimatter.platform.Seam.MODEL_LIGHT ? v[o + 6] : 0;
            int blk = Math.max(packed & 0xFFFF, uv2 & 0xFFFF);
            int sky = Math.max(packed >> 16 & 0xFFFF, uv2 >>> 16);
            int light = blk | sky << 16;
            int n = ee.vance.antimatter.platform.Seam.MODEL_LIGHT ? v[o + 7] : 0;
            byte bnx = (byte) n;
            byte bny = (byte) (n >> 8);
            byte bnz = (byte) (n >> 16);
            if (bnx != 0 || bny != 0 || bnz != 0) {
                nx = bnx / 127f;
                ny = bny / 127f;
                nz = bnz / 127f;
            }
            float x = Float.intBitsToFloat(v[o]) + tx;
            float y = Float.intBitsToFloat(v[o + 1]) + ty;
            float z = Float.intBitsToFloat(v[o + 2]) + tz;
            float u = Float.intBitsToFloat(v[o + 4]);
            float vv = Float.intBitsToFloat(v[o + 5]);
            if (raw) {
                long p = base + (long) l * 32L;
                org.lwjgl.system.MemoryUtil.memPutFloat(p, x);
                org.lwjgl.system.MemoryUtil.memPutFloat(p + 4L, y);
                org.lwjgl.system.MemoryUtil.memPutFloat(p + 8L, z);
                org.lwjgl.system.MemoryUtil.memPutInt(p + 12L, net.minecraft.util.FastColor.ABGR32.fromArgb32(argb));
                org.lwjgl.system.MemoryUtil.memPutFloat(p + 16L, u);
                org.lwjgl.system.MemoryUtil.memPutFloat(p + 20L, vv);
                org.lwjgl.system.MemoryUtil.memPutInt(p + 24L, light);
                org.lwjgl.system.MemoryUtil.memPutByte(p + 28L, normalByte(nx));
                org.lwjgl.system.MemoryUtil.memPutByte(p + 29L, normalByte(ny));
                org.lwjgl.system.MemoryUtil.memPutByte(p + 30L, normalByte(nz));
            } else {
                bb.addVertex(x, y, z, argb, u, vv, NO_OVERLAY, light, nx, ny, nz);
            }
        }
        if (raw) {
            acc.antimatter$vertices(acc.antimatter$vertices() + 4);
            acc.antimatter$vertexPointer(base + 96L);
        }
        if (c.rec != null) {
            // a selected shader pack's extended vertex: colour without face shade and smooth lighting, the latter alone
            float shade = c.shades[(quad.isShade() ? 6 : 0) + quad.getDirection().ordinal()];
            c.rec.quad(bb, v, red, green, blue, b0, b1, b2, b3, shade);
        }
    }

    /** BufferBuilder.normalIntValue. */
    private static byte normalByte(float value) {
        return (byte) ((int) (net.minecraft.util.Mth.clamp(value, -1.0F, 1.0F) * 127.0F) & 0xFF);
    }

    /** Raw quad writes: little-endian memory (BufferBuilder's own byte order then matches) and no foreign hook on the builder. */
    static volatile boolean RAW_OK = java.nio.ByteOrder.nativeOrder() == java.nio.ByteOrder.LITTLE_ENDIAN;

    // ---------------------------------------------------------------- vanilla's AO tables, read from vanilla

    static final class Adj {
        int c0;
        int c1;
        int c2;
        int c3;
        boolean nonCubic;
        int[] w0;
        int[] w1;
        int[] w2;
        int[] w3;
        int r0;
        int r1;
        int r2;
        int r3;
    }

    static final Adj[] ADJ = new Adj[6];
    static final boolean TABLES_OK;

    static {
        boolean ok = false;
        try {
            Class<?> adj = Class.forName("net.minecraft.client.renderer.block.ModelBlockRenderer$AdjacencyInfo");
            Class<?> size = Class.forName("net.minecraft.client.renderer.block.ModelBlockRenderer$SizeInfo");
            Class<?> remap = Class.forName("net.minecraft.client.renderer.block.ModelBlockRenderer$AmbientVertexRemap");
            Method adjOf = adj.getDeclaredMethod("fromFacing", Direction.class);
            Method remapOf = remap.getDeclaredMethod("fromFacing", Direction.class);
            adjOf.setAccessible(true);
            remapOf.setAccessible(true);
            Field corners = field(adj, "corners");
            Field nonCubic = field(adj, "doNonCubicWeight");
            Field[] weights = {field(adj, "vert0Weights"), field(adj, "vert1Weights"), field(adj, "vert2Weights"), field(adj, "vert3Weights")};
            Field shapeIdx = field(size, "shape");
            Field[] verts = {field(remap, "vert0"), field(remap, "vert1"), field(remap, "vert2"), field(remap, "vert3")};
            for (Direction dir : DIRS) {
                Object ai = adjOf.invoke(null, dir);
                Object ri = remapOf.invoke(null, dir);
                Adj a = new Adj();
                Direction[] cs = (Direction[]) corners.get(ai);
                a.c0 = Snapshot.OFF[cs[0].ordinal()];
                a.c1 = Snapshot.OFF[cs[1].ordinal()];
                a.c2 = Snapshot.OFF[cs[2].ordinal()];
                a.c3 = Snapshot.OFF[cs[3].ordinal()];
                a.nonCubic = nonCubic.getBoolean(ai);
                int[][] ws = new int[4][8];
                for (int k = 0; k < 4; k++) {
                    Object[] arr = (Object[]) weights[k].get(ai);
                    for (int m = 0; m < 8; m++) {
                        ws[k][m] = shapeIdx.getInt(arr[m]);
                    }
                }
                a.w0 = ws[0];
                a.w1 = ws[1];
                a.w2 = ws[2];
                a.w3 = ws[3];
                a.r0 = verts[0].getInt(ri);
                a.r1 = verts[1].getInt(ri);
                a.r2 = verts[2].getInt(ri);
                a.r3 = verts[3].getInt(ri);
                ADJ[dir.ordinal()] = a;
            }
            ok = true;
        } catch (Throwable t) {
            ee.vance.antimatter.core.Log.warn("Mesher: vanilla AO tables not readable (" + t + "), mesher off");
        }
        TABLES_OK = ok;
    }

    private static Field field(Class<?> c, String name) throws NoSuchFieldException {
        Field f = c.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }
}
