package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import rip.antimatter.frame.Pictures;

@Mixin(Minecraft.class)
abstract class SavePicture {
    @Inject(method="dispatchKeypresses", at=@At(value="INVOKE", target="Lnet/minecraft/util/ScreenShotHelper;saveScreenshot(Ljava/io/File;IILnet/minecraft/client/shader/Framebuffer;)Lnet/minecraft/util/text/ITextComponent;"), cancellable=true)
    private void am$photo(CallbackInfo ci) {
        if (Pictures.offer((Minecraft)(Object)this,null)) ci.cancel();
    }

    @Inject(method="runGameLoop",at=@At("HEAD"))
    private void am$pictures(CallbackInfo ci) { Pictures.poll(); }
}
