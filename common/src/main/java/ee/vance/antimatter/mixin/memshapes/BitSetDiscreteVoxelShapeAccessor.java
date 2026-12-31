package ee.vance.antimatter.mixin.memshapes;

import net.minecraft.world.phys.shapes.BitSetDiscreteVoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.BitSet;

@Mixin(BitSetDiscreteVoxelShape.class)
public interface BitSetDiscreteVoxelShapeAccessor {
    @Accessor("storage")
    BitSet antimatter$storage();

    @Accessor("xMin")
    int antimatter$xMin();

    @Accessor("yMin")
    int antimatter$yMin();

    @Accessor("zMin")
    int antimatter$zMin();

    @Accessor("xMax")
    int antimatter$xMax();

    @Accessor("yMax")
    int antimatter$yMax();

    @Accessor("zMax")
    int antimatter$zMax();
}
