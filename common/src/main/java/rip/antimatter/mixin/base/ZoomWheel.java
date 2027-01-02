package rip.antimatter.mixin.base;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import rip.antimatter.client.Zoom;

/** The wheel changes the zoom while its key is held. */
@Mixin(Minecraft.class)
abstract class ZoomWheel {
    @ModifyExpressionValue(method = "runTickMouse", at = @At(value = "INVOKE", target = "Lorg/lwjgl/input/Mouse;getEventDWheel()I", remap = false))
    private int am$wheel(int turned) {
        return Zoom.wheel(turned / 120.) ? 0 : turned;
    }
}
