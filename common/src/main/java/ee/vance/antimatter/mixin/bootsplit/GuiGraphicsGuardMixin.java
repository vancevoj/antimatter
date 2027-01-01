package ee.vance.antimatter.mixin.bootsplit;

import ee.vance.antimatter.boot.Deferred;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Safety net while models are not loaded yet: item icons are skipped instead of crashing on a missing model. */
@Mixin(GuiGraphics.class)
public abstract class GuiGraphicsGuardMixin {
    @Inject(method = "renderItem(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;IIII)V", at = @At("HEAD"), cancellable = true, require = 0)
    private void antimatter$item(CallbackInfo ci) {
        if (Deferred.pending()) {
            ee.vance.antimatter.boot.NeedTime.early("item icon draw");
            ci.cancel();
        }
    }

    @Inject(method = "renderItemDecorations(Lnet/minecraft/client/gui/Font;Lnet/minecraft/world/item/ItemStack;IILjava/lang/String;)V", at = @At("HEAD"), cancellable = true, require = 0)
    private void antimatter$decorations(CallbackInfo ci) {
        if (Deferred.pending()) {
            ee.vance.antimatter.boot.NeedTime.early("item icon draw");
            ci.cancel();
        }
    }
}
