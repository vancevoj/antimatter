package ee.vance.antimatter.mixin.progcache;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.pipeline.GlslCompiler;
import com.mojang.blaze3d.pipeline.ShaderSource;
import com.mojang.renderpearl.api.device.DeviceInfo;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import ee.vance.antimatter.boot.ShaderFile;
import net.minecraft.client.renderer.ShaderDefines;
import org.spongepowered.asm.mixin.Mixin;

import java.nio.ByteBuffer;

/** shaders.programCache: a shader that was compiled at an earlier start comes from disk (see {@link ShaderFile}). */
@Mixin(GlslCompiler.class)
abstract class GlslFileMixin {
    @WrapMethod(method = "compileToSpv")
    private ByteBuffer antimatter$file(String name, String source, ShaderType type, ShaderDefines defines, ShaderSource sources, DeviceInfo device, Operation<ByteBuffer> own) throws Exception {
        return ShaderFile.get(name, source, type, defines, sources, device, () -> own.call(name, source, type, defines, sources, device));
    }
}
