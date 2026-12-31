package ee.vance.antimatter.mixin.wglean;

import com.google.common.collect.ImmutableList;
import ee.vance.antimatter.worldgen.WorldgenLean;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.material.MaterialRuleList;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;

import javax.annotation.Nullable;
import java.util.List;

/**
 * worldgen.lean: the noise chunk's material rules (aquifer, ore veins) walked by index instead of a new iterator for
 * every block of every new chunk (22 MB/s on a 4 thread computer in flight). An overwrite of the four-line vanilla loop
 * (any injector here would allocate a callback object on the same call); vanilla's loop stays as the fallback.
 */
@Mixin(MaterialRuleList.class)
public abstract class MaterialRuleListLeanMixin {
    @Shadow @Final private List<NoiseChunk.BlockStateFiller> materialRuleList;

    /**
     * @author Antimatter (worldgen.lean)
     * @reason Same fillers in the same order with the same early exit; an immutable list read by index.
     */
    @Nullable
    @Overwrite
    public BlockState calculate(DensityFunction.FunctionContext context) {
        List<NoiseChunk.BlockStateFiller> list = this.materialRuleList;
        if (list instanceof ImmutableList && WorldgenLean.on()) {
            for (int i = 0, n = list.size(); i < n; i++) {
                BlockState s = list.get(i).calculate(context);
                if (s != null) {
                    return s;
                }
            }
            return null;
        }
        for (NoiseChunk.BlockStateFiller filler : list) {
            BlockState s = filler.calculate(context);
            if (s != null) {
                return s;
            }
        }
        return null;
    }
}
