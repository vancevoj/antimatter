package ee.vance.antimatter.mixin.lessgarbage;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.frame.CameraFog;
import net.minecraft.client.Camera;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.material.FogType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** frame.lessGarbage: the fog type at the camera, once per camera setup (see {@link CameraFog}). */
@Mixin(Camera.class)
public abstract class CameraFogMixin implements CameraFog.CameraView {
    @Shadow
    private BlockGetter level;

    @Override
    public BlockGetter antimatter$level() {
        return this.level;
    }

    @Inject(method = "setup", at = @At("HEAD"))
    private void antimatter$setup(CallbackInfo ci) {
        CameraFog.setup();
    }

    @WrapMethod(method = "getFluidInCamera")
    private FogType antimatter$fogType(Operation<FogType> original) {
        return CameraFog.get((Camera) (Object) this, original);
    }
}
