package rip.antimatter.land;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import rip.antimatter.animtex.AnimTex;
import rip.antimatter.animtex.SpriteState;

import java.util.List;

/** How Minecraft 1.20.1 draws a block: between its own code for that and {@link LandClose}. */
final class LandModels implements BlockAndTintGetter, VertexConsumer {
    /** Water has no depth here, so both of its sides are seen, as in the game. */
    static final boolean SINGLE = false;

    private final LandClose to;
    private final BlockRenderDispatcher blocks = Minecraft.getInstance().getBlockRenderer();
    private final PoseStack pose = new PoseStack();
    private final RandomSource random = RandomSource.create();
    private float x, y, z, u, v;
    private int colour;

    LandModels(LandClose to) {
        this.to = to;
    }

    static boolean cube(BlockState s) {
        return s.isSolidRender(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
    }

    /** One stands on it. */
    static boolean stands(BlockState s) {
        return s.blocksMotion();
    }

    static TextureAtlasSprite picture(BlockState s) {
        return Minecraft.getInstance().getBlockRenderer().getBlockModelShaper().getParticleIcon(s);
    }

    /** @return the pictures it used that move, for {@link #seen} */
    Object[] during(Runnable work) {
        boolean outer = AnimTex.beginCompile();
        ModelBlockRenderer.enableCaching();
        try {
            work.run();
        } finally {
            ModelBlockRenderer.clearCache();
            AnimTex.endCompile(outer);
        }
        return AnimTex.collected();
    }

    /** These are on the screen in this frame, so they have to move. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    static void seen(List<Object> moving) {
        AnimTex.seen((List<SpriteState>) (List) moving);
    }

    void fluid(BlockPos at, BlockState state, FluidState fluid) {
        to.through(fluid.is(net.minecraft.tags.FluidTags.WATER));
        blocks.renderLiquid(at, this, this, state, fluid);
    }

    void block(BlockPos at, int ix, int iy, int iz, BlockState state) {
        to.through(ItemBlockRenderTypes.getChunkRenderType(state) == RenderType.translucent());
        pose.pushPose();
        pose.translate(ix, iy, iz);
        random.setSeed(state.getSeed(at));
        blocks.renderBatched(state, at, this, pose, this, true, random);
        pose.popPose();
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
        return Minecraft.getInstance().level.getLightEngine(); // nobody asks it: the light is above
    }

    @Override
    public float getShade(Direction side, boolean shade) {
        if (!shade || !to.shaded) return 1;
        return switch (side) {
            case DOWN -> .5f;
            case UP -> 1;
            case NORTH, SOUTH -> .8f;
            default -> .6f;
        };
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
    public int getMinBuildHeight() {
        return to.low;
    }

    // ---- what the game tells

    @Override
    public VertexConsumer vertex(double x, double y, double z) {
        this.x = (float) x;
        this.y = (float) y;
        this.z = (float) z;
        return this;
    }

    @Override
    public VertexConsumer color(int r, int g, int b, int a) {
        colour = r & 255 | (g & 255) << 8 | (b & 255) << 16 | (a & 255) << 24;
        return this;
    }

    @Override
    public VertexConsumer uv(float u, float v) {
        this.u = u;
        this.v = v;
        return this;
    }

    @Override
    public VertexConsumer overlayCoords(int u, int v) {
        return this;
    }

    private int lit;

    @Override
    public VertexConsumer uv2(int u, int v) {
        lit = Math.min(15, (u & 0xFFFF) >> 4) | Math.min(15, (v & 0xFFFF) >> 4) << 4; // lamps, sky
        return this;
    }

    @Override
    public VertexConsumer normal(float nx, float ny, float nz) {
        return this;
    }

    @Override
    public void endVertex() {
        to.corner(x, y, z, colour, u, v, lit);
    }

    @Override
    public void defaultColor(int r, int g, int b, int a) {
    }

    @Override
    public void unsetDefaultColor() {
    }
}
