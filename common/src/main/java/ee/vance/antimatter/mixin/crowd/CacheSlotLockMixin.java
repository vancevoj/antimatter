package ee.vance.antimatter.mixin.crowd;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.multiplayer.CacheSlot;
import org.spongepowered.asm.mixin.Mixin;

/**
 * What an item model looked up for a world is written down in two steps, the value and then the world it belongs to. All cores of the crowd share the item models: without a
 * lock another core may see the new world with the old value, or a table that is not finished yet (processors like Apple's do not keep the order by themselves).
 */
@Mixin(CacheSlot.class)
abstract class CacheSlotLockMixin {
    @WrapMethod(method = "compute")
    private Object antimatter$one(CacheSlot.Cleaner<?> context, Operation<Object> game) {
        synchronized (this) {
            return game.call(context);
        }
    }
}
