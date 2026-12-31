package ee.vance.antimatter.mixin.oledthings;

import net.minecraft.world.level.block.entity.ChestLidController;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The lid state a chest's client tick moves. */
@Mixin(ChestLidController.class)
public interface BlockEntityIdleOledAccess {
    @Accessor("shouldBeOpen")
    boolean antimatter$open();

    @Accessor("openness")
    float antimatter$openness();

    @Accessor("oOpenness")
    float antimatter$oOpenness();
}
