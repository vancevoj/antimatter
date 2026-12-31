package ee.vance.antimatter.mixin.wgaquifer;

import com.llamalad7.mixinextras.injector.ModifyReceiver;
import ee.vance.antimatter.worldgen.AquiferFast;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The noise chunk's per block material rule ({@code aquifer.computeSubstance(context, density)}, the lambda of its
 * constructor) calls a vanilla noise aquifer through {@link AquiferFast.Route}, made once per noise chunk: the fast
 * path without any per block object. Every other use of the chunk's aquifer (the fluid update flag, carvers) sees the
 * aquifer itself.
 */
@Mixin(NoiseChunk.class)
public abstract class NoiseChunkAquiferMixin implements AquiferFast.Surface {
    @Unique private AquiferFast.Route antimatter$route;
    @org.spongepowered.asm.mixin.Shadow @org.spongepowered.asm.mixin.Final
    private it.unimi.dsi.fastutil.longs.Long2IntMap preliminarySurfaceLevel;
    /** {@code this::computePreliminarySurfaceLevel}, made once (vanilla's method makes one per call). */
    @Unique private java.util.function.LongToIntFunction antimatter$compute;

    @org.spongepowered.asm.mixin.Shadow
    private int computePreliminarySurfaceLevel(long packedColumn) {
        throw new AssertionError();
    }

    /**
     * Vanilla's preliminarySurfaceLevel: the same quart column key, the same memo map and the same compute method,
     * without a new bound method object per call (the sky bound asks twelve columns per aquifer cell).
     */
    @Override
    public int antimatter$preliminary(int x, int z) {
        java.util.function.LongToIntFunction f = antimatter$compute;
        if (f == null) {
            f = antimatter$compute = this::computePreliminarySurfaceLevel;
        }
        int i = net.minecraft.core.QuartPos.toBlock(net.minecraft.core.QuartPos.fromBlock(x));
        int j = net.minecraft.core.QuartPos.toBlock(net.minecraft.core.QuartPos.fromBlock(z));
        return preliminarySurfaceLevel.computeIfAbsent(net.minecraft.server.level.ColumnPos.asLong(i, j), f);
    }

    @ModifyReceiver(method = "lambda$new$0", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/levelgen/Aquifer;computeSubstance(Lnet/minecraft/world/level/levelgen/DensityFunction$FunctionContext;D)Lnet/minecraft/world/level/block/state/BlockState;"))
    private Aquifer antimatter$route(Aquifer aquifer, DensityFunction.FunctionContext context, double substance) {
        AquiferFast.Route r = antimatter$route;
        if (r != null && r.real() == aquifer) {
            return r;
        }
        if (!(aquifer instanceof AquiferFast.Fast)) {
            return aquifer;
        }
        r = new AquiferFast.Route(aquifer);
        antimatter$route = r;
        return r;
    }
}
