package ee.vance.antimatter.mixin.terrain;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.preprocessor.GlslPreprocessor;
import com.mojang.blaze3d.shaders.Program;
import ee.vance.antimatter.terrain.RawShaderSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.ArrayList;
import java.util.List;

/** Terrain variants from an already preprocessed source compile that text as is (RawShaderSource). */
@Mixin(Program.class)
abstract class ProgramRawSourceMixin {
    @WrapOperation(method = "compileShaderInternal", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/preprocessor/GlslPreprocessor;process(Ljava/lang/String;)Ljava/util/List;"))
    private static List<String> antimatter$rawSource(GlslPreprocessor preprocessor, String source, Operation<List<String>> original,
                                                     @Local(argsOnly = true, ordinal = 0) String name) {
        if (RawShaderSource.active(name)) {
            List<String> raw = new ArrayList<>(1);
            raw.add(source);
            return raw;
        }
        return original.call(preprocessor, source);
    }
}
