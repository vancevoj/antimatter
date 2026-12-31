package ee.vance.antimatter.mixin.gui;

import net.minecraft.client.gui.render.DynamicAtlasAllocator;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** The game counts which items are new to see whether all fit. When they fit even if all were new there is nothing to count. */
@Mixin(DynamicAtlasAllocator.class)
abstract class AtlasRoomMixin {
    @Shadow @Final private List<?> slots;
    @Shadow @Final private Map<?, ?> usedSlotByKey;

    @Inject(method = "hasSpaceForAll", at = @At("HEAD"), cancellable = true)
    private void antimatter$plenty(Set<?> keys, CallbackInfoReturnable<Boolean> cir) {
        if (usedSlotByKey.size() + keys.size() <= slots.size()) cir.setReturnValue(true);
    }
}
