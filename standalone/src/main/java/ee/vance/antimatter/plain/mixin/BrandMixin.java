package ee.vance.antimatter.plain.mixin;

import net.minecraft.client.ClientBrandRetriever;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Servers and crash reports see that this game is not plain Minecraft. */
@Mixin(ClientBrandRetriever.class)
abstract class BrandMixin {
    @Inject(method = "getClientModName", at = @At("HEAD"), cancellable = true, remap = false)
    private static void antimatter$brand(CallbackInfoReturnable<String> ci) { ci.setReturnValue("antimatter"); }
}
