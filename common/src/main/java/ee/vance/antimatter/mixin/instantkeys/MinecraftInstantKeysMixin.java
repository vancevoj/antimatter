package ee.vance.antimatter.mixin.instantkeys;

import ee.vance.antimatter.gui.InstantKeys;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** After this frame's ticks and before its drawing: screen keys pressed since are handled now (see {@link InstantKeys}). */
@Mixin(Minecraft.class)
abstract class MinecraftInstantKeysMixin {
    @Inject(method = "renderFrame", at = @At("HEAD"))
    private void antimatter$instantKeys(boolean advance, CallbackInfo ci) {
        if (advance) InstantKeys.beforeRender((Minecraft) (Object) this);
    }
}
