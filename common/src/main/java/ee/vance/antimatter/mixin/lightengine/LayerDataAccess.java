package ee.vance.antimatter.mixin.lightengine;

import net.minecraft.world.level.chunk.DataLayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** A light layer's raw nibbles (null while every value is the fill value) and its fill value, read without copying. */
@Mixin(DataLayer.class)
public interface LayerDataAccess {
    @Accessor("data")
    byte[] antimatter$raw();

    @Accessor("defaultValue")
    int antimatter$fill();
}
