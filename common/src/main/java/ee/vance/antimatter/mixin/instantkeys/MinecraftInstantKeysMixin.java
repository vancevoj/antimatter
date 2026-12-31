package ee.vance.antimatter.mixin.instantkeys;

import ee.vance.antimatter.gui.InstantKeys;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** After this frame's ticks and before its render: screen keys pressed since are handled now (see {@link InstantKeys}). */
@Mixin(Minecraft.class)
public abstract class MinecraftInstantKeysMixin implements InstantKeys.Host {
    @Invoker("openChatScreen")
    public abstract void antimatter$openChatScreen(String defaultText);

    @Inject(method = "runTick", require = 0,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/sounds/SoundManager;updateSource(Lnet/minecraft/client/Camera;)V"))
    private void antimatter$instantKeys(boolean renderLevel, CallbackInfo ci) {
        if (renderLevel) {
            InstantKeys.beforeRender((Minecraft) (Object) this);
        }
    }
}
