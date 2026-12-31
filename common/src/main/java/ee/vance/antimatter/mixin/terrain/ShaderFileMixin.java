package ee.vance.antimatter.mixin.terrain;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.modern.Shaders;
import net.minecraft.client.renderer.ShaderManager;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Every whole shader file passes here once when it is loaded. */
@Mixin(ShaderManager.class)
abstract class ShaderFileMixin {
    @ModifyExpressionValue(method = "loadShader", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/packs/resources/Resource;readAllAsString()Ljava/lang/String;"))
    private static String antimatter$text(String text, @Local(argsOnly = true) Identifier path) {
        return Shaders.file(path.getPath(), text);
    }
}
