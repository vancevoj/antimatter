package ee.vance.antimatter.mixin.crowd;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.item.properties.numeric.NeedleDirectionHelper;
import net.minecraft.world.entity.ItemOwner;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;

/** Compass and clock needles swing: one needle for all items of a kind, so one core at a time may move it. */
@Mixin(NeedleDirectionHelper.class)
abstract class NeedleCrowdMixin {
    @WrapMethod(method = "get")
    private float antimatter$one(ItemStack stack, ClientLevel level, ItemOwner owner, int seed, Operation<Float> game) {
        synchronized (this) {
            return game.call(stack, level, owner, seed);
        }
    }
}
