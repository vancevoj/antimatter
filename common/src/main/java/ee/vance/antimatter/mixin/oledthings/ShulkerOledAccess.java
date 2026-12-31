package ee.vance.antimatter.mixin.oledthings;

import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ShulkerBoxBlockEntity.class)
public interface ShulkerOledAccess {
    @Accessor("progress")
    float antimatter$progress();

    @Accessor("progressOld")
    float antimatter$progressOld();
}
