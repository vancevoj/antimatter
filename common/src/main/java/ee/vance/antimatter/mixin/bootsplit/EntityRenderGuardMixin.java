package ee.vance.antimatter.mixin.bootsplit;

import ee.vance.antimatter.boot.Deferred;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin({EntityRenderDispatcher.class, BlockRenderDispatcher.class})
public abstract class EntityRenderGuardMixin {
    @Inject(method = {"render", "renderSingleBlock"}, at = @At("HEAD"), cancellable = true, require = 0)
    private void antimatter$skip(CallbackInfo ci) {
        if (Deferred.pending()) {
            ee.vance.antimatter.boot.NeedTime.early("entity or block draw");
            ci.cancel();
        }
    }
}
