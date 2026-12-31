package ee.vance.antimatter.mixin.windowclear;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.frame.WindowClear;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The frame-start clear of the window (see {@link WindowClear}). */
@Mixin(Minecraft.class)
public abstract class MinecraftWindowClearMixin {
    @WrapOperation(method = "runTick", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderSystem;clear(IZ)V", ordinal = 0))
    private void antimatter$windowClear(int mask, boolean checkError, Operation<Void> original) {
        int remaining = WindowClear.mask(mask);
        if (remaining != 0 || checkError) original.call(remaining, checkError);
    }
}
