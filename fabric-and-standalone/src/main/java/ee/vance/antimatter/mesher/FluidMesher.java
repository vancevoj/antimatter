package ee.vance.antimatter.mesher;

import com.mojang.blaze3d.vertex.BufferBuilder;
import net.minecraft.client.renderer.chunk.RenderChunkRegion;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions;
import net.neoforged.neoforge.client.textures.FluidSpriteCache;

/**
 * BlockRenderDispatcher.renderLiquid + LiquidBlockRenderer.tesselate (NeoForge 21.1), step by step, with block states
 * and light read from the section snapshot. Every hook a mod can implement (custom renderer, tint, sprites, overlay,
 * flow, backward up face, adjacent face hiding) is called as vanilla calls it, with the region.
 */
final class FluidMesher {
    private final BlockPos.MutableBlockPos p1 = new BlockPos.MutableBlockPos();
    private final float[] weights = new float[2];

    void render(FastCompiler fc, FastCompiler.Ctx c, int self, BlockPos pos, BufferBuilder buffer, BlockState blockState, FluidState fluidState) {
        RenderChunkRegion level = c.region;
        if (IClientFluidTypeExtensions.of(fluidState).renderFluid(fluidState, level, pos, buffer, blockState)) {
            return;
        }
        Snapshot s = c.snap;
        BlockState[] st = s.states;
        int iDown = self - Snapshot.S2;
        int iUp = self + Snapshot.S2;
        int iNorth = self - Snapshot.S;
        int iSouth = self + Snapshot.S;
        int iWest = self - 1;
        int iEast = self + 1;
        BlockState blockstate = st[iDown];
        BlockState blockstate1 = st[iUp];
        BlockState blockstate2 = st[iNorth];
        FluidState fluidstate2 = blockstate2.getFluidState();
        BlockState blockstate3 = st[iSouth];
        FluidState fluidstate3 = blockstate3.getFluidState();
        BlockState blockstate4 = st[iWest];
        FluidState fluidstate4 = blockstate4.getFluidState();
        BlockState blockstate5 = st[iEast];
        FluidState fluidstate5 = blockstate5.getFluidState();
        boolean flag1 = !hides(blockstate1, Direction.DOWN, fluidState);
        boolean flag2 = shouldRenderFace(level, pos, fluidState, blockState, Direction.DOWN, blockstate)
                && !occludedByNeighbor(level, pos, Direction.DOWN, 0.8888889F, blockstate);
        boolean flag3 = shouldRenderFace(level, pos, fluidState, blockState, Direction.NORTH, blockstate2);
        boolean flag4 = shouldRenderFace(level, pos, fluidState, blockState, Direction.SOUTH, blockstate3);
        boolean flag5 = shouldRenderFace(level, pos, fluidState, blockState, Direction.WEST, blockstate4);
        boolean flag6 = shouldRenderFace(level, pos, fluidState, blockState, Direction.EAST, blockstate5);
        if (!(flag1 || flag2 || flag6 || flag5 || flag3 || flag4)) {
            // Vanilla asks for the sprites and the tint first; both are pure lookups and nothing is drawn here.
            return;
        }
        TextureAtlasSprite[] sprites = FluidSpriteCache.getFluidSprites(level, pos, fluidState);
        int i = IClientFluidTypeExtensions.of(fluidState).getTintColor(fluidState, level, pos);
        float alpha = (float) (i >> 24 & 255) / 255.0F;
        float f = (float) (i >> 16 & 0xFF) / 255.0F;
        float f1 = (float) (i >> 8 & 0xFF) / 255.0F;
        float f2 = (float) (i & 0xFF) / 255.0F;
        float f3 = c.shades[6 + Direction.DOWN.ordinal()];
        float f4 = c.shades[6 + Direction.UP.ordinal()];
        float f5 = c.shades[6 + Direction.NORTH.ordinal()];
        float f6 = c.shades[6 + Direction.WEST.ordinal()];
        Fluid fluid = fluidState.getType();
        float f11 = height(st, fluid, self, blockState, fluidState);
        float f7;
        float f8;
        float f9;
        float f10;
        if (f11 >= 1.0F) {
            f7 = 1.0F;
            f8 = 1.0F;
            f9 = 1.0F;
            f10 = 1.0F;
        } else {
            float f12 = height(st, fluid, iNorth, blockstate2, fluidstate2);
            float f13 = height(st, fluid, iSouth, blockstate3, fluidstate3);
            float f14 = height(st, fluid, iEast, blockstate5, fluidstate5);
            float f15 = height(st, fluid, iWest, blockstate4, fluidstate4);
            f7 = averageHeight(st, fluid, f11, f12, f14, iNorth + 1);
            f8 = averageHeight(st, fluid, f11, f12, f15, iNorth - 1);
            f9 = averageHeight(st, fluid, f11, f13, f14, iSouth + 1);
            f10 = averageHeight(st, fluid, f11, f13, f15, iSouth - 1);
        }
        double f36 = pos.getX() & 15;
        double f37 = pos.getY() & 15;
        double f38 = pos.getZ() & 15;
        float f16 = flag2 ? 0.001F : 0.0F;
        if (flag1 && !occludedByNeighbor(level, pos, Direction.UP, Math.min(Math.min(f8, f10), Math.min(f9, f7)), blockstate1)) {
            f8 -= 0.001F;
            f10 -= 0.001F;
            f9 -= 0.001F;
            f7 -= 0.001F;
            Vec3 vec3 = fluidState.getFlow(level, pos);
            float f17;
            float f18;
            float f19;
            float f20;
            float f21;
            float f22;
            float f23;
            float f24;
            if (vec3.x == 0.0 && vec3.z == 0.0) {
                TextureAtlasSprite sp = sprites[0];
                f17 = sp.getU(0.0F);
                f21 = sp.getV(0.0F);
                f18 = f17;
                f22 = sp.getV(1.0F);
                f19 = sp.getU(1.0F);
                f23 = f22;
                f20 = f19;
                f24 = f21;
            } else {
                TextureAtlasSprite sp = sprites[1];
                float f25 = (float) Mth.atan2(vec3.z, vec3.x) - (float) (Math.PI / 2);
                float f26 = Mth.sin(f25) * 0.25F;
                float f27 = Mth.cos(f25) * 0.25F;
                f17 = sp.getU(0.5F + (-f27 - f26));
                f21 = sp.getV(ee.vance.antimatter.platform.Seam.MOJANG_SUMS ? 0.5F + (-f27 + f26) : 0.5F + -f27 + f26);
                f18 = sp.getU(ee.vance.antimatter.platform.Seam.MOJANG_SUMS ? 0.5F + (-f27 + f26) : 0.5F + -f27 + f26);
                f22 = sp.getV(ee.vance.antimatter.platform.Seam.MOJANG_SUMS ? 0.5F + (f27 + f26) : 0.5F + f27 + f26);
                f19 = sp.getU(ee.vance.antimatter.platform.Seam.MOJANG_SUMS ? 0.5F + (f27 + f26) : 0.5F + f27 + f26);
                f23 = sp.getV(0.5F + (f27 - f26));
                f20 = sp.getU(0.5F + (f27 - f26));
                f24 = sp.getV(0.5F + (-f27 - f26));
            }
            float f53 = (f17 + f18 + f19 + f20) / 4.0F;
            float f54 = (f21 + f22 + f23 + f24) / 4.0F;
            float f55 = sprites[0].uvShrinkRatio();
            f17 = Mth.lerp(f55, f17, f53);
            f18 = Mth.lerp(f55, f18, f53);
            f19 = Mth.lerp(f55, f19, f53);
            f20 = Mth.lerp(f55, f20, f53);
            f21 = Mth.lerp(f55, f21, f54);
            f22 = Mth.lerp(f55, f22, f54);
            f23 = Mth.lerp(f55, f23, f54);
            f24 = Mth.lerp(f55, f24, f54);
            int l = lightColor(s, self);
            float f57 = f4 * f;
            float f29 = f4 * f1;
            float f30 = f4 * f2;
            vertex(buffer, f36 + 0.0F, f37 + f8, f38 + 0.0F, f57, f29, f30, alpha, f17, f21, l);
            vertex(buffer, f36 + 0.0F, f37 + f10, f38 + 1.0F, f57, f29, f30, alpha, f18, f22, l);
            vertex(buffer, f36 + 1.0F, f37 + f9, f38 + 1.0F, f57, f29, f30, alpha, f19, f23, l);
            vertex(buffer, f36 + 1.0F, f37 + f7, f38 + 0.0F, f57, f29, f30, alpha, f20, f24, l);
            if (fluidState.shouldRenderBackwardUpFace(level, p1.setWithOffset(pos, Direction.UP))) {
                vertex(buffer, f36 + 0.0F, f37 + f8, f38 + 0.0F, f57, f29, f30, alpha, f17, f21, l);
                vertex(buffer, f36 + 1.0F, f37 + f7, f38 + 0.0F, f57, f29, f30, alpha, f20, f24, l);
                vertex(buffer, f36 + 1.0F, f37 + f9, f38 + 1.0F, f57, f29, f30, alpha, f19, f23, l);
                vertex(buffer, f36 + 0.0F, f37 + f10, f38 + 1.0F, f57, f29, f30, alpha, f18, f22, l);
            }
        }
        if (flag2) {
            float f40 = sprites[0].getU0();
            float f41 = sprites[0].getU1();
            float f42 = sprites[0].getV0();
            float f43 = sprites[0].getV1();
            int k = lightColor(s, iDown);
            float f46 = f3 * f;
            float f48 = f3 * f1;
            float f50 = f3 * f2;
            vertex(buffer, f36, f37 + f16, f38 + 1.0F, f46, f48, f50, alpha, f40, f43, k);
            vertex(buffer, f36, f37 + f16, f38, f46, f48, f50, alpha, f40, f42, k);
            vertex(buffer, f36 + 1.0F, f37 + f16, f38, f46, f48, f50, alpha, f41, f42, k);
            vertex(buffer, f36 + 1.0F, f37 + f16, f38 + 1.0F, f46, f48, f50, alpha, f41, f43, k);
        }
        int j = lightColor(s, self);
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            float f44;
            float f45;
            double f47;
            double f49;
            double f51;
            double f52;
            boolean flag7;
            int n;
            switch (direction) {
                case NORTH -> {
                    f44 = f8;
                    f45 = f7;
                    f47 = f36;
                    f51 = f36 + 1.0F;
                    f49 = f38 + 0.001F;
                    f52 = f38 + 0.001F;
                    flag7 = flag3;
                    n = iNorth;
                }
                case SOUTH -> {
                    f44 = f9;
                    f45 = f10;
                    f47 = f36 + 1.0F;
                    f51 = f36;
                    f49 = f38 + 1.0F - 0.001F;
                    f52 = f38 + 1.0F - 0.001F;
                    flag7 = flag4;
                    n = iSouth;
                }
                case WEST -> {
                    f44 = f10;
                    f45 = f8;
                    f47 = f36 + 0.001F;
                    f51 = f36 + 0.001F;
                    f49 = f38 + 1.0F;
                    f52 = f38;
                    flag7 = flag5;
                    n = iWest;
                }
                default -> {
                    f44 = f7;
                    f45 = f9;
                    f47 = f36 + 1.0F - 0.001F;
                    f51 = f36 + 1.0F - 0.001F;
                    f49 = f38;
                    f52 = f38 + 1.0F;
                    flag7 = flag6;
                    n = iEast;
                }
            }
            if (flag7 && !occludedByNeighbor(level, pos, direction, Math.max(f44, f45), st[n])) {
                BlockPos blockpos = p1.setWithOffset(pos, direction);
                TextureAtlasSprite sp2 = sprites[1];
                if (sprites[2] != null) {
                    if (st[n].antimatter$shouldDisplayFluidOverlay(level, blockpos, fluidState)) {
                        sp2 = sprites[2];
                    }
                }
                float f56 = sp2.getU(0.0F);
                float f58 = sp2.getU(0.5F);
                float f59 = sp2.getV((1.0F - f44) * 0.5F);
                float f60 = sp2.getV((1.0F - f45) * 0.5F);
                float f31 = sp2.getV(0.5F);
                float f32 = direction.getAxis() == Direction.Axis.Z ? f5 : f6;
                float f33 = f4 * f32 * f;
                float f34 = f4 * f32 * f1;
                float f35 = f4 * f32 * f2;
                vertex(buffer, f47, f37 + f44, f49, f33, f34, f35, alpha, f56, f59, j);
                vertex(buffer, f51, f37 + f45, f52, f33, f34, f35, alpha, f58, f60, j);
                vertex(buffer, f51, f37 + f16, f52, f33, f34, f35, alpha, f58, f31, j);
                vertex(buffer, f47, f37 + f16, f49, f33, f34, f35, alpha, f56, f31, j);
                if (sp2 != sprites[2]) {
                    vertex(buffer, f47, f37 + f16, f49, f33, f34, f35, alpha, f56, f31, j);
                    vertex(buffer, f51, f37 + f16, f52, f33, f34, f35, alpha, f58, f31, j);
                    vertex(buffer, f51, f37 + f45, f52, f33, f34, f35, alpha, f58, f60, j);
                    vertex(buffer, f47, f37 + f44, f49, f33, f34, f35, alpha, f56, f59, j);
                }
            }
        }
    }

    private boolean shouldRenderFace(RenderChunkRegion level, BlockPos pos, FluidState fluidState, BlockState selfState, Direction direction, BlockState otherState) {
        return !occludedByState(level, direction.getOpposite(), 1.0F, pos, selfState)
                && !hides(otherState, direction.getOpposite(), fluidState);
    }

    // BlockState.antimatter$shouldHideAdjacentFluidFace(direction, fluid) takes no level or position: remembered per thread for
    // (state, direction, fluid state) by identity (NeoForge's default looks the fluid types up in a map every call).
    private static final int HIDE = 1 << 10;
    private final BlockState[] hideState = new BlockState[HIDE];
    private final FluidState[] hideFluid = new FluidState[HIDE];
    private final byte[] hideDir = new byte[HIDE];
    private final boolean[] hideVal = new boolean[HIDE];

    private boolean hides(BlockState state, Direction dir, FluidState fluid) {
        int h = ((System.identityHashCode(state) * 31 + System.identityHashCode(fluid)) * 8 + dir.ordinal()) * 0x9E3779B9 >>> 22;
        for (int p = 0; p < 4; p++) {
            int k = (h + p) & (HIDE - 1);
            if (hideState[k] == state && hideFluid[k] == fluid && hideDir[k] == dir.ordinal()) {
                return hideVal[k];
            }
            if (hideState[k] == null) {
                break;
            }
        }
        boolean v = state.antimatter$shouldHideAdjacentFluidFace(dir, fluid);
        int k = h & (HIDE - 1);
        for (int p = 0; p < 4; p++) {
            if (hideState[(h + p) & (HIDE - 1)] == null) {
                k = (h + p) & (HIDE - 1);
                break;
            }
        }
        hideState[k] = state;
        hideFluid[k] = fluid;
        hideDir[k] = (byte) dir.ordinal();
        hideVal[k] = v;
        return v;
    }

    private boolean occludedByNeighbor(RenderChunkRegion level, BlockPos pos, Direction side, float height, BlockState state) {
        return occludedByState(level, side, height, p1.setWithOffset(pos, side), state);
    }

    private boolean occludedByState(RenderChunkRegion level, Direction face, float height, BlockPos pos, BlockState state) {
        if (state.canOcclude()) {
            VoxelShape b = state.getOcclusionShape(level, pos);
            // Shapes.blockOccudes(box(0, 0, 0, 1, height, 1), b, face) depends on nothing else: remembered per shape
            // object, face and height (the shape is still asked every time, with the real position).
            long fh = (long) Float.floatToRawIntBits(height) << 3 | face.ordinal();
            int h = (System.identityHashCode(b) * 0x9E3779B9 ^ (int) (fh ^ fh >>> 29) * 0x85EBCA6B) & (OCC - 1);
            for (int p = 0; p < 4; p++) {
                int k = (h + p) & (OCC - 1);
                if (occShape[k] == b && occKey[k] == fh) {
                    return occVal[k];
                }
            }
            VoxelShape a = Shapes.box(0.0, 0.0, 0.0, 1.0, (double) height, 1.0);
            boolean v = Shapes.blockOccudes(a, b, face);
            int k = h;
            for (int p = 0; p < 4; p++) {
                if (occShape[(h + p) & (OCC - 1)] == null) {
                    k = (h + p) & (OCC - 1);
                    break;
                }
            }
            occShape[k] = b;
            occKey[k] = fh;
            occVal[k] = v;
            return v;
        }
        return false;
    }

    private static final int OCC = 1 << 10;
    private final VoxelShape[] occShape = new VoxelShape[OCC];
    private final long[] occKey = new long[OCC];
    private final boolean[] occVal = new boolean[OCC];

    private float averageHeight(BlockState[] st, Fluid fluid, float currentHeight, float height1, float height2, int at) {
        if (!(height2 >= 1.0F) && !(height1 >= 1.0F)) {
            float[] w = weights;
            w[0] = 0.0F;
            w[1] = 0.0F;
            if (height2 > 0.0F || height1 > 0.0F) {
                BlockState bs = st[at];
                float f = height(st, fluid, at, bs, bs.getFluidState());
                if (f >= 1.0F) {
                    return 1.0F;
                }
                addWeighted(w, f);
            }
            addWeighted(w, currentHeight);
            addWeighted(w, height2);
            addWeighted(w, height1);
            return w[0] / w[1];
        }
        return 1.0F;
    }

    private static void addWeighted(float[] output, float height) {
        if (height >= 0.8F) {
            output[0] += height * 10.0F;
            output[1] += 10.0F;
        } else if (height >= 0.0F) {
            output[0] += height;
            output[1]++;
        }
    }

    private static float height(BlockState[] st, Fluid fluid, int at, BlockState blockState, FluidState fluidState) {
        if (fluid.isSame(fluidState.getType())) {
            BlockState above = st[at + Snapshot.S2];
            return fluid.isSame(above.getFluidState().getType()) ? 1.0F : fluidState.getOwnHeight();
        }
        return !blockState.isSolid() ? 0.0F : -1.0F;
    }

    /** LiquidBlockRenderer.getLightColor: both of the two light colors are vanilla's LevelRenderer.getLightColor(level, pos). */
    private static int lightColor(Snapshot s, int at) {
        int i = s.light(at);
        int j = s.light(at + Snapshot.S2);
        int k = i & 0xFF;
        int l = j & 0xFF;
        int i1 = i >> 16 & 0xFF;
        int j1 = j >> 16 & 0xFF;
        return (k > l ? k : l) | (i1 > j1 ? i1 : j1) << 16;
    }

    /** addVertex().setColor(float...).setUv().setLight().setNormal(0, 1, 0): same bytes through the fast path. */
    private static void vertex(BufferBuilder b, double x, double y, double z, float red, float green, float blue, float alpha, float u, float v, int light) {
        int r = (int) (red * 255.0F) & 0xFF;
        int g = (int) (green * 255.0F) & 0xFF;
        int bl = (int) (blue * 255.0F) & 0xFF;
        int a = (int) (alpha * 255.0F) & 0xFF;
        b.addVertex((float) x, (float) y, (float) z, a << 24 | r << 16 | g << 8 | bl, u, v, 0, light, 0.0F, 1.0F, 0.0F);
    }
}
