package ee.vance.antimatter.mixin.skycolor;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.fx.SkyColor;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.util.CubicSampler;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The fog colour's biome blur without allocation, kept per cell and position (see {@link SkyColor}). */
@Mixin(FogRenderer.class)
public abstract class FogRendererColorMixin {
    @WrapOperation(method = "setupColor", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/util/CubicSampler;gaussianSampleVec3(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/util/CubicSampler$Vec3Fetcher;)Lnet/minecraft/world/phys/Vec3;"))
    private static Vec3 antimatter$fogBlur(Vec3 vec, CubicSampler.Vec3Fetcher fetcher, Operation<Vec3> original,
                                           @Local(argsOnly = true) ClientLevel level, @Local(argsOnly = true, ordinal = 0) float partialTicks) {
        return SkyColor.fog(level, partialTicks, vec, fetcher, original);
    }
}
