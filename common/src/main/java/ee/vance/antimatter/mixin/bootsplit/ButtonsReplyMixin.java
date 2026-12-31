package ee.vance.antimatter.mixin.bootsplit;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.boot.Replies;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Multiplayer and Realms look usable until the account's permissions are known (see {@link Replies}). */
@Mixin(TitleScreen.class)
abstract class ButtonsReplyMixin {
    @WrapOperation(method = "getMultiplayerDisabledReason", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;allowsMultiplayer()Z"))
    private boolean antimatter$guess(Minecraft mc, Operation<Boolean> own) {
        return Replies.guess(mc) ? mc.allowsMultiplayer : own.call(mc);
    }
}
