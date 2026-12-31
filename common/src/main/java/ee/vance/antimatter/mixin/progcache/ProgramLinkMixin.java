package ee.vance.antimatter.mixin.progcache;

import com.mojang.blaze3d.shaders.Shader;
import com.mojang.blaze3d.shaders.ProgramManager;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.gpu.gl.ProgramCache;
import net.minecraft.client.renderer.ShaderInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** shaders.programCache: an instance whose shader compiles were deferred links from the cache, or compiles now. */
@Mixin(ProgramManager.class)
abstract class ProgramLinkMixin {
    @Inject(method = "linkShader", at = @At("HEAD"), cancellable = true)
    private static void antimatter$link(Shader shader, CallbackInfo ci) {
        int vs = ((ProgramAccess) shader.getVertexProgram()).antimatter$id();
        int fs = ((ProgramAccess) shader.getFragmentProgram()).antimatter$id();
        if (!ProgramCache.isDeferred(vs) && !ProgramCache.isDeferred(fs)) {
            return;
        }
        List<String> attributes = shader instanceof ShaderInstance si ? si.getVertexFormat().getElementAttributeNames() : List.of();
        boolean done;
        try {
            done = ProgramCache.link(shader, vs, fs, attributes);
        } catch (IllegalStateException compile) {
            throw compile; // a shader that does not compile: the instance fails as it would have at its compile
        } catch (Throwable t) {
            Guard.fail(Feature.SHADER_CACHE, t);
            done = false;
        }
        if (done) {
            ci.cancel();
        } else {
            // the cache failed midway: compile what still waits, then vanilla's link
            for (int s : new int[]{vs, fs}) {
                if (ProgramCache.isDeferred(s)) {
                    ProgramCache.deleted(s);
                    org.lwjgl.opengl.GL20C.glCompileShader(s);
                }
            }
        }
    }
}
