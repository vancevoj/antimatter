package ee.vance.antimatter.mixin.oledthings;

import net.minecraft.world.level.block.entity.ChestLidController;
import net.minecraft.world.level.block.entity.EnderChestBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(EnderChestBlockEntity.class)
public interface EnderChestOledAccess {
    @Accessor("chestLidController")
    ChestLidController antimatter$lid();
}
