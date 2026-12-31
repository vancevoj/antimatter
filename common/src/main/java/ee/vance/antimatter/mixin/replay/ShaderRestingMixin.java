package ee.vance.antimatter.mixin.replay;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.modern.Shaders;
import net.minecraft.client.renderer.ShaderManager;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Every shader file passes here when it is loaded: those for entities, text and items learn to add an offset. */
@Mixin(ShaderManager.class)
abstract class ShaderRestingMixin {
    @ModifyExpressionValue(method = "loadShader", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/packs/resources/Resource;readAllAsString()Ljava/lang/String;"))
    private static String antimatter$text(String source, @Local(argsOnly = true) Identifier id) {
        return Shaders.source(id, source);
    }
}
