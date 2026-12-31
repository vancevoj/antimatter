package ee.vance.antimatter.mixin.lessgarbage;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.frame.CameraFog;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.RenderRegionCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * frame.lessGarbage: compileSections's region cache, made every frame, is one kept object emptied first. The cache is
 * only used inside the call (each build takes its region at once) and an emptied one is the same as a new one.
 */
@Mixin(LevelRenderer.class)
public abstract class RegionCacheReuseMixin {
    @WrapOperation(method = "compileSections", at = @At(value = "NEW", target = "()Lnet/minecraft/client/renderer/chunk/RenderRegionCache;"))
    private RenderRegionCache antimatter$regionCache(Operation<RenderRegionCache> original) {
        return CameraFog.regionCache(original);
    }
}
