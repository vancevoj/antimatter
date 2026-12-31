package ee.vance.antimatter.mixin.wglean;

import ee.vance.antimatter.worldgen.WorldgenLean;
import net.minecraft.world.level.levelgen.DensityFunction;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

/**
 * worldgen.lean: a density function sum (DensityFunctions.Ap2 ADD) fills its second operand into a per thread scratch
 * array (zeroed, exactly as long) instead of a new array per call (5.5 MB/s on a 4 thread computer in flight). An
 * overwrite with vanilla's four cases in vanilla's arithmetic; the new array stays where the fast path is off.
 */
@Mixin(targets = "net.minecraft.world.level.levelgen.DensityFunctions$Ap2")
public abstract class DensitySumLeanMixin {
    @Shadow @Final private DensityFunction argument1;
    @Shadow @Final private DensityFunction argument2;

    /** The operation (0 add, 1 multiply, 2 min, 3 max), read once; -1 until then. */
    @Unique private int antimatter$kind = -1;

    /**
     * @author Antimatter (worldgen.lean)
     * @reason Same operations in the same order; the sum's second operand goes to a zeroed scratch array.
     */
    @Overwrite
    public void fillArray(double[] array, DensityFunction.ContextProvider provider) {
        int kind = this.antimatter$kind;
        if (kind < 0) {
            kind = this.antimatter$kind = WorldgenLean.ap2Kind(this);
        }
        if (kind == 4) {
            // the operation could not be read: point by point through this function's own compute (same values)
            provider.fillAllDirectly(array, (DensityFunction) (Object) this);
            return;
        }
        this.argument1.fillArray(array, provider);
        switch (kind) {
            case 0 -> {
                double[] other = WorldgenLean.borrow(array.length);
                if (other == null) {
                    other = new double[array.length];
                    this.argument2.fillArray(other, provider);
                    for (int k = 0; k < array.length; k++) {
                        array[k] += other[k];
                    }
                } else {
                    try {
                        this.argument2.fillArray(other, provider);
                        for (int k = 0; k < array.length; k++) {
                            array[k] += other[k];
                        }
                    } finally {
                        WorldgenLean.giveBack();
                    }
                }
            }
            case 1 -> {
                for (int j = 0; j < array.length; j++) {
                    double d1 = array[j];
                    array[j] = d1 == 0.0 ? 0.0 : d1 * this.argument2.compute(provider.forIndex(j));
                }
            }
            case 2 -> {
                double d3 = this.argument2.minValue();
                for (int l = 0; l < array.length; l++) {
                    double d4 = array[l];
                    array[l] = d4 < d3 ? d4 : Math.min(d4, this.argument2.compute(provider.forIndex(l)));
                }
            }
            case 3 -> {
                double d0 = this.argument2.maxValue();
                for (int i = 0; i < array.length; i++) {
                    double d2 = array[i];
                    array[i] = d2 > d0 ? d2 : Math.max(d2, this.argument2.compute(provider.forIndex(i)));
                }
            }
            default -> {
            }
        }
    }
}
