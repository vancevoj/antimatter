package ee.vance.antimatter.mixin.regioncopy;

import com.google.common.collect.ImmutableMap;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.modern.Regions;
import net.minecraft.client.renderer.chunk.SectionCopy;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Map;

/** chunks.regionCopies: a snapshot of a section takes the section's own data and its chunk's list of block entities once. */
@Mixin(SectionCopy.class)
abstract class SectionCopyMixin {
    @WrapOperation(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/chunk/PalettedContainer;copy()Lnet/minecraft/world/level/chunk/PalettedContainer;"))
    private PalettedContainer<BlockState> antimatter$share(PalettedContainer<BlockState> live, Operation<PalettedContainer<BlockState>> original) {
        return Regions.on() ? Regions.share(live) : original.call(live);
    }

    @WrapOperation(method = "<init>", at = @At(value = "INVOKE", target = "Lcom/google/common/collect/ImmutableMap;copyOf(Ljava/util/Map;)Lcom/google/common/collect/ImmutableMap;"))
    private ImmutableMap<BlockPos, BlockEntity> antimatter$entities(Map<BlockPos, BlockEntity> map, Operation<ImmutableMap<BlockPos, BlockEntity>> original, @Local(argsOnly = true) LevelChunk chunk) {
        return Regions.on() ? Regions.entities(chunk, map) : original.call(map);
    }
}
