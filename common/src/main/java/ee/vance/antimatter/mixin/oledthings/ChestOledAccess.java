package ee.vance.antimatter.mixin.oledthings;

import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.ChestLidController;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ChestBlockEntity.class)
public interface ChestOledAccess {
    @Accessor("chestLidController")
    ChestLidController antimatter$lid();
}
