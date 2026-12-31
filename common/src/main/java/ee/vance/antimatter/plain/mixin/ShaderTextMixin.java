package ee.vance.antimatter.plain.mixin;

import com.mojang.blaze3d.pipeline.ShaderSource;
import ee.vance.antimatter.modern.Shaders;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Every included shader file passes here once when it is loaded. */
@Mixin(ShaderSource.CachedIncludeSource.class)
abstract class ShaderTextMixin {
    @ModifyVariable(method = "create", at = @At("HEAD"), argsOnly = true)
    private static String antimatter$text(String source, Identifier id) {
        return Shaders.include(id.getPath(), source);
    }
}
