package rip.antimatter.terrain;

import rip.antimatter.core.Feature;
import rip.antimatter.core.Guard;
import rip.antimatter.early.LazyModel;
import net.minecraft.block.Block;
import net.minecraft.block.BlockLeaves;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.renderer.block.model.*;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.init.Blocks;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.IBlockAccess;
import java.util.*;
import java.util.concurrent.atomic.AtomicReferenceArray;

/** A block's six joins determine both hidden faces and the depth of its exposed leaves.
 * Only the terrain paths request these models. Their quads live as long as the atlas. */
public final class LeafModel implements IBakedModel {
    private static final EnumFacing[] SIDES = EnumFacing.values();
    private final IBakedModel base;
    private final List<BakedQuad>[] faces;

    private static boolean leaf(Block block) {
        return block == Blocks.LEAVES || block == Blocks.LEAVES2;
    }

    public static IBakedModel select(IBakedModel model, IBlockState state, IBlockAccess world, BlockPos pos) {
        if (!(state.getBlock() instanceof BlockLeaves) || !Feature.LEAF_CULL.on() || !leaf(state.getBlock())) return model;
        LeafTextures atlas = LeafTextures.current();
        if (atlas == null || model == null) return model;
        try {
            Shapes shapes = atlas.models.get(model);
            if (shapes == null) {
                // Forge wraps vanilla cubes to supply item perspectives. Inspect the actual six quads once.
                if (model.getClass() != SimpleBakedModel.class && !(model instanceof LazyModel)
                        && !model.getClass().getName().equals("net.minecraftforge.client.model.PerspectiveMapWrapper")
                        && !model.getClass().getName().startsWith("net.minecraftforge.client.model.ModelLoader$VanillaModelWrapper$")) return model;
                shapes = atlas.models.computeIfAbsent(model, key -> new Shapes(atlas, key, state));
            }
            if (!shapes.valid) return model;
            int mask = 0;
            for (int side = 0; side < 6; side++)
                if (leaf(world.getBlockState(pos.offset(SIDES[side])).getBlock())) mask |= 1 << side;
            if (mask == 0) return model;
            int x = pos.getX(), y = pos.getY(), z = pos.getZ();
            // The position contributes one pattern bit, independent of face and depth.
            int index = mask | (LeafFill.variant(63, 0, x, y, z) & 1) << 6;
            LeafModel ready = shapes.models.get(index);
            if (ready != null) return ready;
            shapes.models.compareAndSet(index, null, new LeafModel(model, shapes, mask, x, y, z));
            return shapes.models.get(index);
        } catch (RuntimeException | LinkageError problem) {
            Guard.fail(Feature.LEAF_CULL, "build leaf surfaces", problem);
            return model;
        }
    }

    @SuppressWarnings("unchecked")
    private LeafModel(IBakedModel base, Shapes shapes, int mask, int x, int y, int z) {
        this.base = base;
        faces = new List[6];
        for (int side = 0; side < 6; side++) {
            if ((mask & 1 << side) != 0) faces[side] = Collections.emptyList();
            else faces[side] = shapes.tiles[side][1 + LeafFill.variant(mask, side, x, y, z)];
        }
    }

    static final class Shapes {
        final AtomicReferenceArray<LeafModel> models = new AtomicReferenceArray<>(128);
        final boolean valid;
        final List<BakedQuad>[][] tiles;

        @SuppressWarnings("unchecked")
        Shapes(LeafTextures atlas, IBakedModel model, IBlockState state) {
            tiles = new List[6][5];
            valid = prepare(atlas, model, state);
        }

        private boolean prepare(LeafTextures atlas, IBakedModel model, IBlockState state) {
            // Some versions put the six cube faces in one list without cull directions.
            // Accept that shape only if every direction occurs once, on the matching cube plane.
            List<BakedQuad> general = model.getQuads(state, null, 0);
            if (!general.isEmpty() && general.size() != 6) return false;
            for (EnumFacing side : SIDES) {
                int f = side.ordinal();
                List<BakedQuad> faces = model.getQuads(state, side, 0);
                if (!general.isEmpty()) {
                    if (!faces.isEmpty()) return false;
                    for (BakedQuad part : general) {
                        if (part.getFace() == side) {
                            if (!faces.isEmpty()) return false;
                            faces = Collections.singletonList(part);
                        }
                    }
                }
                if (faces.size() != 1) return false;
                BakedQuad quad = faces.get(0);
                if (quad.getClass() != BakedQuad.class || quad.getFace() != side) return false;
                int[] vertices = quad.getVertexData();
                if (vertices.length != 28 && vertices.length != 32) return false;
                int stride = vertices.length / 4, corners = 0;
                for (int i = 0; i < vertices.length; i += stride) {
                    float x = Float.intBitsToFloat(vertices[i]), y = Float.intBitsToFloat(vertices[i+1]);
                    float z = Float.intBitsToFloat(vertices[i+2]);
                    if ((x != 0 && x != 1) || (y != 0 && y != 1) || (z != 0 && z != 1)) return false;
                    if ((f < 2 ? y : f < 4 ? z : x) != (f & 1)) return false;
                    corners |= 1 << ((int)x | (int)y << 1 | (int)z << 2);
                }
                if (Integer.bitCount(corners) != 4) return false;
                TextureAtlasSprite original = quad.getSprite();
                tiles[f][0] = faces;
                for (int i = 0; i < 4; i++) {
                    TextureAtlasSprite changed = atlas.copy(original, i);
                    if (original == null || original == changed) { tiles[f][i+1] = faces; continue; }
                    int[] copy = vertices.clone();
                    float du = changed.getMinU() - original.getMinU(), dv = changed.getMinV() - original.getMinV();
                    for (int j = 0; j < copy.length; j += stride) {
                        copy[j+4] = Float.floatToRawIntBits(Float.intBitsToFloat(copy[j+4]) + du);
                        copy[j+5] = Float.floatToRawIntBits(Float.intBitsToFloat(copy[j+5]) + dv);
                    }
                    tiles[f][i+1] = Collections.singletonList(new BakedQuad(copy, quad.getTintIndex(), side, changed));
                }
            }
            return true;
        }
    }

    @Override public boolean isAmbientOcclusion() { return base.isAmbientOcclusion(); }
    @Override public boolean isGui3d() { return base.isGui3d(); }
    @Override public boolean isBuiltInRenderer() { return base.isBuiltInRenderer(); }
    @Override public TextureAtlasSprite getParticleTexture() { return base.getParticleTexture(); }
    @Override public ItemCameraTransforms getItemCameraTransforms() { return base.getItemCameraTransforms(); }
    @Override public ItemOverrideList getOverrides() { return base.getOverrides(); }
    @Override public List<BakedQuad> getQuads(IBlockState state, EnumFacing face, long seed) {
        return face == null ? Collections.emptyList() : faces[face.ordinal()];
    }
}
