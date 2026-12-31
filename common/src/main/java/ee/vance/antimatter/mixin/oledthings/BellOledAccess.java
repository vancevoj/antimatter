package ee.vance.antimatter.mixin.oledthings;

import net.minecraft.world.level.block.entity.BellBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(BellBlockEntity.class)
public interface BellOledAccess {
    @Accessor("resonating")
    boolean antimatter$resonating();
}
