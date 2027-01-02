package rip.antimatter.mixin.antialias;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import rip.antimatter.scale.AntiAlias;
import net.minecraft.client.renderer.GameRenderer;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** render.antiAlias: the world of a frame is drawn moved by a part of a pixel. What is in view is decided without it. */
@Mixin(GameRenderer.class)
abstract class GameRendererAntiAliasMixin {
    @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;resetProjectionMatrix(Lorg/joml/Matrix4f;)V"))
    private void antimatter$move(GameRenderer self, Matrix4f projection, Operation<Void> original) {
        AntiAlias.project(projection);
        original.call(self, projection);
    }
}
