package ee.vance.antimatter.plain.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Shader names may carry a namespace: "antimatter:terrain" is assets/antimatter/shaders/core/terrain. */
@Mixin(ShaderInstance.class)
abstract class ShaderInstanceMixin {
    @WrapOperation(method = {"<init>", "getOrCreate"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/resources/ResourceLocation;withDefaultNamespace(Ljava/lang/String;)Lnet/minecraft/resources/ResourceLocation;"))
    private static ResourceLocation antimatter$name(String path, Operation<ResourceLocation> original) {
        int colon = path.indexOf(':'), dir = path.lastIndexOf('/', colon < 0 ? 0 : colon);
        return colon < 0 ? original.call(path) : ResourceLocation.fromNamespaceAndPath(path.substring(dir + 1, colon), path.substring(0, dir + 1) + path.substring(colon + 1));
    }
}
