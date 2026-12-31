package ee.vance.antimatter.mixin.wgaquifer;

import ee.vance.antimatter.worldgen.AquiferFast;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.NoiseColumn;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import net.minecraft.world.level.levelgen.densityfunction.ScopedDensityBuffer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Arrays;

/** The two walks through a column of a noise chunk, as one loop inside the aquifer. */
@Mixin(NoiseChunk.class)
public abstract class NoiseChunkColumnMixin {
    @Shadow @Final private DensityVolume volume;
    @Shadow @Final private Aquifer aquifer;
    @Shadow @Final private ScopedDensityBuffer densityBuffer;
    @Shadow @Final private NoiseColumn mutableColumn;

    @Shadow
    private int getColumnMaxY(int x, int z) {
        throw new AssertionError();
    }

    @Inject(method = "findColumnMaxY", at = @At("HEAD"), cancellable = true)
    private static void antimatter$top(DensityVolume volume, int x, int z, ScopedDensityBuffer density, Aquifer aquifer, CallbackInfoReturnable<Integer> cir) {
        if (aquifer instanceof AquiferFast.Fast fast && volume.stepBlockY() == 1 && AquiferFast.active()) {
            cir.setReturnValue(fast.antimatter$top(volume.blockX(x), volume.minBlockY(), volume.blockZ(z), density, volume.indexUnchecked(x, volume.sizeY() - 1, z), volume.sizeY()));
        }
    }

    @Inject(method = "prepareColumn", at = @At("HEAD"), cancellable = true)
    private void antimatter$fill(int x, int z, CallbackInfoReturnable<NoiseColumn> cir) {
        DensityVolume v = this.volume;
        if (!(this.aquifer instanceof AquiferFast.Fast fast) || v.stepBlockY() != 1 || !AquiferFast.active()) {
            return;
        }
        int top = this.getColumnMaxY(x, z);
        NoiseColumn column = this.mutableColumn;
        Arrays.fill(column.blocks, 0, top + 1, NoiseColumn.SOLID);
        Arrays.fill(column.blocks, top + 1, column.blocks.length, NoiseColumn.AIR);
        column.fluidUpdates.clear();
        column.topIndexY = top;
        column.surfaceGradientX = this.getColumnMaxY(Math.min(x + 1, v.sizeX() - 1), z) - this.getColumnMaxY(Math.max(x - 1, 0), z);
        column.surfaceGradientZ = this.getColumnMaxY(x, Math.min(z + 1, v.sizeZ() - 1)) - this.getColumnMaxY(x, Math.max(z - 1, 0));
        fast.antimatter$fill(v.blockX(x), v.minBlockY(), v.blockZ(z), this.densityBuffer, v.indexUnchecked(x, 0, z), top, column.blocks, column.fluidUpdates);
        cir.setReturnValue(column);
    }
}
