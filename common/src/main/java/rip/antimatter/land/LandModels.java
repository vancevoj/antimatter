package rip.antimatter.land;

import com.mojang.blaze3d.vertex.QuadInstance;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.BlockModelLighter;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.block.FluidRenderer;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.level.CardinalLighting;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import org.joml.Vector3fc;

import java.util.List;

/** How Minecraft 26.4.1 draws a block: between its own code for that and {@link LandClose}. */
final class LandModels implements BlockAndTintGetter {
    /** The sky is drawn after the land, where nothing has a depth. So water has one here, and only its outer sides are drawn. */
    static final boolean SINGLE = true;
    private static final CardinalLighting EVEN = new CardinalLighting(1, 1, 1, 1, 1, 1);
    private static final Object[] NONE = {};

    private final LandClose to;
    private final BlockStateModelSet models = Minecraft.getInstance().getModelManager().getBlockStateModelSet();
    private final ModelBlockRenderer blocks = new ModelBlockRenderer(true, true, Minecraft.getInstance().getBlockColors());
    private final FluidRenderer fluids = new FluidRenderer(Minecraft.getInstance().getModelManager().getFluidStateModelSet());

    LandModels(LandClose to) {
        this.to = to;
    }

    static boolean cube(BlockState s) {
        return s.isSolidRender();
    }

    /** One stands on it. */
    static boolean stands(BlockState s) {
        return s.is(BlockTags.BLOCKS_MOTION_IN_HEIGHTMAP);
    }

    static TextureAtlasSprite picture(BlockState s) {
        return Minecraft.getInstance().getModelManager().getBlockStateModelSet().get(s).particleMaterial().sprite();
    }

    /** All pictures move here whether anybody looks or not, so there is none to tell about. */
    Object[] during(Runnable work) {
        BlockModelLighter.enableCaching();
        try {
            work.run();
        } finally {
            BlockModelLighter.clearCache();
        }
        return NONE;
    }

    static void seen(List<Object> moving) {
    }

    void fluid(BlockPos at, BlockState state, FluidState fluid) {
        to.through(fluid.is(FluidTags.WATER));
        fluids.tesselate(this, at, (layer, x, y, z, quad, tint, bright, light) -> {
            int lit = LightCoordsUtil.block(light) | LightCoordsUtil.sky(light) << 4, colour = colour(tint, bright);
            for (int i = 0; i < 4; i++) corner(quad, i, x, y, z, colour, lit);
        }, state, fluid);
    }

    void block(BlockPos at, int ix, int iy, int iz, BlockState state) {
        blocks.tesselateBlock(this::quad, ix, iy, iz, this, at, state, models.get(state), state.getSeed(at));
    }

    private void quad(float x, float y, float z, BakedQuad quad, QuadInstance as) {
        to.through(quad.materialInfo().layer() == ChunkSectionLayer.TRANSLUCENT);
        int shines = quad.materialInfo().lightEmission();
        for (int i = 0; i < 4; i++) {
            int light = as.getLightCoordsWithEmission(i, shines);
            corner(quad, i, x, y, z, colour(as.getColor(), as.getBrightness(i) & 255), Math.min(15, LightCoordsUtil.smoothBlock(light) >> 4) | Math.min(15, LightCoordsUtil.smoothSky(light) >> 4) << 4);
        }
    }

    private void corner(BakedQuad quad, int i, float x, float y, float z, int colour, int lit) {
        Vector3fc p = quad.position(i);
        long uv = quad.packedUV(i);
        to.corner(x + p.x(), y + p.y(), z + p.z(), colour, UVPair.unpackU(uv), UVPair.unpackV(uv), lit);
    }

    /** From blue lowest to red lowest, and as much darker. */
    private static int colour(int argb, int bright) {
        return (argb >> 16 & 255) * bright / 255 | (argb >> 8 & 255) * bright / 255 << 8 | (argb & 255) * bright / 255 << 16 | argb & 0xFF000000;
    }

    // ---- what the game asks

    @Override
    public BlockState getBlockState(BlockPos p) {
        return to.block(p);
    }

    @Override
    public FluidState getFluidState(BlockPos p) {
        return to.block(p).getFluidState();
    }

    @Override
    public BlockEntity getBlockEntity(BlockPos p) {
        return null;
    }

    @Override
    public int getBrightness(LightLayer layer, BlockPos p) {
        return to.light(layer == LightLayer.SKY, p);
    }

    @Override
    public int getRawBrightness(BlockPos p, int less) {
        return Math.max(to.light(false, p), to.light(true, p) - less);
    }

    @Override
    public LevelLightEngine getLightEngine() {
        return LevelLightEngine.EMPTY; // nobody asks it: the light is above
    }

    @Override
    public CardinalLighting cardinalLighting() {
        return to.shaded ? CardinalLighting.DEFAULT : EVEN;
    }

    @Override
    public int getBlockTint(BlockPos p, ColorResolver which) {
        return to.tint(p, which);
    }

    @Override
    public int getHeight() {
        return to.high - to.low;
    }

    @Override
    public int getMinY() {
        return to.low;
    }
}
