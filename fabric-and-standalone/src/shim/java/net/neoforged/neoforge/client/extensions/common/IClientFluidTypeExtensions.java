package net.neoforged.neoforge.client.extensions.common;

import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;

/** Water takes the biome's colour, lava none. */
public enum IClientFluidTypeExtensions {
    WATER, LAVA;
    public static IClientFluidTypeExtensions of(FluidState s) { return s.is(FluidTags.LAVA) ? LAVA : WATER; }
    public boolean renderFluid(FluidState f, BlockAndTintGetter level, BlockPos pos, com.mojang.blaze3d.vertex.VertexConsumer out, BlockState state) { return false; }
    public int getTintColor(FluidState f, BlockAndTintGetter level, BlockPos pos) { return this == LAVA ? -1 : BiomeColors.getAverageWaterColor(level, pos) | 0xFF000000; }
}
