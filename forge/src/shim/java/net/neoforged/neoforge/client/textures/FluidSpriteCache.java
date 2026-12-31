package net.neoforged.neoforge.client.textures;

import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.material.FluidState;

/** Still, flowing and overlay sprite of any fluid, as Forge finds them. */
public final class FluidSpriteCache {
    private FluidSpriteCache() { }
    public static TextureAtlasSprite[] getFluidSprites(BlockAndTintGetter level, BlockPos pos, FluidState fluid) { return net.minecraftforge.client.ForgeHooksClient.getFluidSprites(level, pos, fluid); }
}
