package rip.antimatter.mixin.hiddenland;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.renderer.fog.FogRenderer;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import rip.antimatter.modern.Fog;

import java.nio.ByteBuffer;

@Mixin(FogRenderer.class)
abstract class FogToldMixin {
    @WrapOperation(method = "setupFog", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/fog/FogRenderer;updateBuffer(Ljava/nio/ByteBuffer;ILorg/joml/Vector4f;FFFFFF)V"))
    private void antimatter$told(FogRenderer self, ByteBuffer to, int at, Vector4f colour, float roundStart, float roundEnd, float wideStart, float wideEnd, float sky, float clouds, Operation<Void> game) {
        game.call(self, to, at, colour, roundStart, roundEnd, wideStart, wideEnd, sky, clouds);
        Fog.told(colour, roundStart, roundEnd, wideStart, wideEnd);
    }
}
