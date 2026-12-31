package ee.vance.antimatter.mixin.crowd;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.multiplayer.CacheSlot;
import net.minecraft.client.multiplayer.ClientPacketListener;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.lang.ref.WeakReference;
import java.util.List;

/** Item models remember what they looked up for a world and sign up to be told when it is left: one core of the crowd at a time, or an entry gets lost and keeps the old world. */
@Mixin(ClientPacketListener.class)
abstract class CacheSlotCrowdMixin {
    @Shadow @Final private List<WeakReference<CacheSlot<?, ?>>> cacheSlots;

    @WrapMethod(method = "registerForCleaning")
    private void antimatter$one(CacheSlot<?, ?> slot, Operation<Void> game) {
        synchronized (cacheSlots) {
            game.call(slot);
        }
    }
}
