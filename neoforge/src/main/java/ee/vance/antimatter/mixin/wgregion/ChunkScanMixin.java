package ee.vance.antimatter.mixin.wgregion;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.worldgen.region.Scan;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.blockscan.BlockStateConsumer;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.function.Predicate;

/** worldgen.region: light sources and other wanted blocks of a chunk (see {@link Scan}). */
@Mixin(ChunkAccess.class)
abstract class ChunkScanMixin {
    @WrapOperation(method = "findBlocks(Ljava/util/function/Predicate;Ljava/util/function/BiPredicate;Ljava/util/function/BiConsumer;)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/blockscan/BlockScanUtils;findBlocksInSection(Lnet/minecraft/world/level/chunk/LevelChunkSection;Lnet/minecraft/core/BlockPos;IIIIIILjava/util/function/Predicate;Ljava/util/function/BiPredicate;Lnet/minecraft/world/level/blockscan/BlockStateConsumer;)Z"))
    private boolean antimatter$scan(LevelChunkSection section, BlockPos origin, int x0, int y0, int z0, int x1, int y1, int z1, Predicate<BlockState> wanted, java.util.function.BiPredicate<BlockState, BlockPos> here, BlockStateConsumer to, Operation<Boolean> game) {
        return Feature.WORLDGEN_REGION.on() ? Scan.section(section, origin, wanted, (p, s) -> here.test(s, p) ? to.apply(p, s) : net.minecraft.util.Continuation.CONTINUE) : game.call(section, origin, x0, y0, z0, x1, y1, z1, wanted, here, to);
    }
}
