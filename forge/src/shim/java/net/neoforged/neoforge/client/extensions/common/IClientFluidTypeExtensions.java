package net.neoforged.neoforge.client.extensions.common;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** A fluid's look as Forge's extension of the same name tells it. */
public record IClientFluidTypeExtensions(net.minecraftforge.client.extensions.common.IClientFluidTypeExtensions real) {
    private static final Map<net.minecraftforge.client.extensions.common.IClientFluidTypeExtensions, IClientFluidTypeExtensions> KNOWN = new ConcurrentHashMap<>();
    public static IClientFluidTypeExtensions of(FluidState s) { return KNOWN.computeIfAbsent(net.minecraftforge.client.extensions.common.IClientFluidTypeExtensions.of(s), IClientFluidTypeExtensions::new); }
    public boolean renderFluid(FluidState f, BlockAndTintGetter level, BlockPos pos, com.mojang.blaze3d.vertex.VertexConsumer out, BlockState state) { return false; }
    public int getTintColor(FluidState f, BlockAndTintGetter level, BlockPos pos) { return real.getTintColor(f, level, pos); }
}
