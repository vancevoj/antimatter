package ee.vance.antimatter.mixin.skycolor;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.fx.SkyColor;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.CubicSampler;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The sky colour's biome blur without allocation, kept per cell and position (see {@link SkyColor}). */
@Mixin(ClientLevel.class)
public abstract class ClientLevelSkyColorMixin {
    @WrapOperation(method = "getSkyColor", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/util/CubicSampler;gaussianSampleVec3(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/util/CubicSampler$Vec3Fetcher;)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 antimatter$skyBlur(Vec3 vec, CubicSampler.Vec3Fetcher fetcher, Operation<Vec3> original) {
        return SkyColor.sky((ClientLevel) (Object) this, vec, fetcher, original);
    }
}
