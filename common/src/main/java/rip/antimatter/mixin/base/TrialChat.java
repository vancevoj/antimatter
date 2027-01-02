package rip.antimatter.mixin.base;

import rip.antimatter.bench.Bench;
import net.minecraft.client.gui.GuiNewChat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GuiNewChat.class)
abstract class TrialChat {
    @Inject(method = "printChatMessageWithOptionalDeletion", at = @At("HEAD"), cancellable = true)
    private void am$commands(CallbackInfo ci) { if (Bench.inTrial()) ci.cancel(); }
}
