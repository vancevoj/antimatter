package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.renderer.EntityRenderer;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.client.Minecraft;
import rip.antimatter.frame.Pictures;

@Mixin(EntityRenderer.class)
abstract class WorldPicture {
    @Inject(method="createWorldIcon", at=@At(value="INVOKE",target="Lnet/minecraft/util/ScreenShotHelper;createScreenshot(IILnet/minecraft/client/shader/Framebuffer;)Ljava/awt/image/BufferedImage;"), cancellable=true)
    private void am$icon(CallbackInfo ci) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.getIntegratedServer()!=null && Pictures.offer(mc,mc.getIntegratedServer().getWorldIconFile())) ci.cancel();
    }
}
