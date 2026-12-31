package ee.vance.antimatter.mixin.gridunion;

import net.minecraft.world.phys.shapes.IndirectMerger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(IndirectMerger.class)
public interface IndirectMergerAccess {
    @Accessor("firstIndices")
    int[] antimatter$first();

    @Accessor("secondIndices")
    int[] antimatter$second();
}
