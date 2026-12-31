package ee.vance.antimatter.mixin.bootsplit;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.boot.Replies;
import net.minecraft.client.GameLoadCookie;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;
import java.util.function.Function;

/** The title comes before the answers of the account services; what leads online waits for them (see {@link Replies}). */
@Mixin(Gui.class)
abstract class GuiReplyMixin {
    @Shadow @Final private Minecraft minecraft;

    @WrapOperation(method = "buildInitialScreens", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/Gui;addInitialScreens(Ljava/util/List;)Z"))
    private boolean antimatter$later(Gui self, List<Function<Runnable, Screen>> screens, Operation<Boolean> own, @Local(argsOnly = true) GameLoadCookie cookie) {
        return !Replies.noticesLater(minecraft, cookie) && own.call(self, screens);
    }

    @Inject(method = "setScreen", at = @At("HEAD"), cancellable = true)
    private void antimatter$may(Screen next, CallbackInfo ci) {
        if (!Replies.may(minecraft, next)) ci.cancel();
    }
}
