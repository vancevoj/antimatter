package ee.vance.antimatter.mixin.bootsplit;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.boot.Replies;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The button to the telemetry settings looks usable until the account's permissions are known (see {@link Replies}). */
@Mixin(OptionsScreen.class)
abstract class OptionsReplyMixin {
    @WrapOperation(method = "init", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;allowsTelemetry()Z"))
    private boolean antimatter$guess(Minecraft mc, Operation<Boolean> own) {
        return Replies.guess(mc) || own.call(mc);
    }
}
