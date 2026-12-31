package ee.vance.antimatter.mixin.vulkan;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.blaze3d.pipeline.PipelineBuilder;
import com.mojang.blaze3d.pipeline.ShaderSource;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import ee.vance.antimatter.modern.Shaders;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A shader's text on its way to the compiler (Shaders.core). */
@Mixin(PipelineBuilder.class)
public abstract class LandShaderMixin {
    @ModifyReturnValue(method = "loadShaderSource", at = @At("RETURN"))
    private static String antimatter$text(String text, Identifier id, ShaderType type, ShaderSource source) {
        return Shaders.core(id.getPath(), type == ShaderType.VERTEX, text, () -> source.getShader(id, type == ShaderType.VERTEX ? ShaderType.FRAGMENT : ShaderType.VERTEX));
    }
}
