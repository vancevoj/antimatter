package net.neoforged.neoforge.client.textures;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.FluidState;

/** Still, flowing and overlay sprites of water and lava, looked up again after every resource reload. */
public final class FluidSpriteCache {
    private static volatile TextureAtlasSprite[] water, lava;
    private static volatile Object models;
    private FluidSpriteCache() { }

    public static TextureAtlasSprite[] getFluidSprites(BlockAndTintGetter level, BlockPos pos, FluidState fluid) {
        var shaper = Minecraft.getInstance().getModelManager().getBlockModelShaper();
        TextureAtlasSprite first = shaper.getBlockModel(Blocks.WATER.defaultBlockState()).getParticleIcon();
        if (models != first) {
            synchronized (FluidSpriteCache.class) {
                if (models != first) {
                    lava = new TextureAtlasSprite[]{shaper.getBlockModel(Blocks.LAVA.defaultBlockState()).getParticleIcon(), ModelBakery.LAVA_FLOW.sprite(), null};
                    water = new TextureAtlasSprite[]{first, ModelBakery.WATER_FLOW.sprite(), ModelBakery.WATER_OVERLAY.sprite()};
                    models = first;
                }
            }
        }
        return fluid.is(FluidTags.LAVA) ? lava : water;
    }
}
