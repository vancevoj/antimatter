package ee.vance.antimatter.mixin.fixes;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.renderpearl.api.device.GpuBackend;
import ee.vance.antimatter.modern.MacGraphics;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.PreferredGraphicsApi;
import net.minecraft.client.main.GameConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Macs whose graphics end the program while Vulkan is opened begin with OpenGL ({@link MacGraphics}). */
@Mixin(Minecraft.class)
abstract class MacGraphicsMixin {
    @ModifyExpressionValue(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/PreferredGraphicsApi;getBackendsToTry()[Lcom/mojang/renderpearl/api/device/GpuBackend;"))
    private GpuBackend[] antimatter$order(GpuBackend[] own, @Local(argsOnly = true) GameConfig config) {
        if (!MacGraphics.MAC) return own;
        PreferredGraphicsApi forced = config.game.forcedGraphicsApi;
        return MacGraphics.order(own, ((Minecraft) (Object) this).options.preferredGraphicsBackend().get(), forced != null, config.location.gameDirectory.toPath().resolve("config"),
                SharedConstants.getCurrentVersion().name() + " " + ee.vance.antimatter.plain.Plain.version());
    }

    @Inject(method = "renderFrame", at = @At("RETURN"))
    private void antimatter$works(boolean advance, CallbackInfo ci) {
        if (MacGraphics.MAC) MacGraphics.works();
    }
}
