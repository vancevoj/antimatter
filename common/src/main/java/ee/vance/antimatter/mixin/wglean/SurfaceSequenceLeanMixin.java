package ee.vance.antimatter.mixin.wglean;

import com.google.common.collect.ImmutableList;
import ee.vance.antimatter.worldgen.LeanSurface;
import ee.vance.antimatter.worldgen.WorldgenLean;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;

import javax.annotation.Nullable;
import java.util.List;

/**
 * worldgen.lean: a surface rule sequence walked by index instead of a new iterator for every block column step of
 * every new chunk (9 MB/s on a 4 thread computer in flight). An overwrite of the vanilla loop; vanilla's loop stays as
 * the fallback ({@link LeanSurface}, which may name the protected rule type).
 */
@Mixin(targets = "net.minecraft.world.level.levelgen.SurfaceRules$SequenceRule")
public abstract class SurfaceSequenceLeanMixin {
    @SuppressWarnings("rawtypes")
    @Shadow @Final private List rules;

    /**
     * @author Antimatter (worldgen.lean)
     * @reason Same rules in the same order with the same early exit; an immutable list read by index.
     */
    @Nullable
    @Overwrite
    public BlockState tryApply(int x, int y, int z) {
        List<?> list = this.rules;
        if (list instanceof ImmutableList && WorldgenLean.on()) {
            return LeanSurface.byIndex(list, x, y, z);
        }
        return LeanSurface.vanilla(list, x, y, z);
    }
}
