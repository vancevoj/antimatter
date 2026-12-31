package ee.vance.antimatter.mixin.clouds;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.modern.CloudsAhead;
import net.minecraft.client.renderer.CloudRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import java.nio.ByteBuffer;

/** render.clouds: see {@link CloudsAhead}. */
@Mixin(CloudRenderer.class)
abstract class CloudsAheadMixin {
    @Shadow private CloudRenderer.TextureData texture;

    @WrapOperation(method = "prepare(ILnet/minecraft/client/CloudStatus;FILnet/minecraft/world/phys/Vec3;JF)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/CloudRenderer;buildMesh(Lnet/minecraft/client/renderer/CloudRenderer$RelativeCameraPos;Ljava/nio/ByteBuffer;IIZI)V"))
    private void antimatter$ahead(CloudRenderer self, CloudRenderer.RelativeCameraPos height, ByteBuffer to, int x, int z, boolean fancy, int radius, Operation<Void> game) {
        CloudsAhead.build(to, () -> texture, height, x, z, fancy, radius, (b, cx, cz) -> game.call(self, height, b, cx, cz, fancy, radius));
    }
}
