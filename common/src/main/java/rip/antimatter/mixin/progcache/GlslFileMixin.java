package rip.antimatter.mixin.progcache;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.renderpearl.frontend.shaders.GlslCompiler;
import com.mojang.renderpearl.api.pipeline.ShaderSource;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.backend.api.SpvModule;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import rip.antimatter.boot.ShaderFile;
import rip.antimatter.start.Start;
import net.minecraft.client.renderer.ShaderDefines;
import org.spongepowered.asm.mixin.Mixin;

/** shaders.programCache: a shader that was compiled at an earlier start comes from disk (see {@link ShaderFile}). */
@Mixin(GlslCompiler.class)
abstract class GlslFileMixin {
    @WrapMethod(method = "compileToSpv")
    private SpvModule antimatter$file(String name, String source, ShaderType type, ShaderDefines defines, ShaderSource sources, Operation<SpvModule> own) throws Exception {
        var device = Start.COMPILING.isBound() ? Start.COMPILING.get() : RenderSystem.getDevice();
        return ShaderFile.get(name, source, type, defines, sources, device.getDeviceInfo(), () -> own.call(name, source, type, defines, sources));
    }
}
