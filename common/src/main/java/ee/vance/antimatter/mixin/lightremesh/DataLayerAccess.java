package ee.vance.antimatter.mixin.lightremesh;

import net.minecraft.world.level.chunk.DataLayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Raw nibbles of a light layer, read without allocating (DataLayer.getData() would allocate an empty layer). */
@Mixin(DataLayer.class)
public interface DataLayerAccess {
    @Accessor("data")
    byte[] antimatter$data();

    @Accessor("defaultValue")
    int antimatter$defaultValue();
}
