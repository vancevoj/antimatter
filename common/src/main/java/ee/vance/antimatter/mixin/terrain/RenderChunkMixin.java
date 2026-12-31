package ee.vance.antimatter.mixin.terrain;

import ee.vance.antimatter.terrain.*;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.chunk.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.nio.FloatBuffer;

@Mixin(RenderChunk.class)
abstract class RenderChunkMixin implements Sections.OnSection {
    @Shadow public CompiledChunk compiledChunk;
    @Unique private RenderGlobal.ContainerLocalRenderInformation am$info;

    @Override public RenderGlobal.ContainerLocalRenderInformation am$info() {
        RenderGlobal.ContainerLocalRenderInformation i = am$info;
        return i != null ? i : (am$info = ((RenderChunk) (Object) this).renderGlobal.new ContainerLocalRenderInformation((RenderChunk) (Object) this, null, 0));
    }

    /** Four buffers for every section, visible or not, are not needed: the store has its own. */
    @Redirect(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/OpenGlHelper;useVbo()Z"))
    private boolean am$noBuffers() { return !Sections.on() && OpenGlHelper.useVbo(); }

    /** Nor is a piece of memory outside of Java, seventeen thousand of them at sixteen chunks. */
    @Redirect(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GLAllocation;createDirectFloatBuffer(I)Ljava/nio/FloatBuffer;"))
    private FloatBuffer am$noMemory(int size) { return Sections.on() ? null : GLAllocation.createDirectFloatBuffer(size); }

    /** Nor is a matrix, which the game reads back from OpenGL whenever a section moves. */
    @Inject(method = "initModelviewMatrix", at = @At("HEAD"), cancellable = true)
    private void am$noMatrix(CallbackInfo ci) { if (Sections.on()) ci.cancel(); }

    @Inject(method = "setCompiledChunk", at = @At("HEAD")) private void am$replace(CompiledChunk c, CallbackInfo ci) { if (c != compiledChunk) Sections.release(compiledChunk); }
    @Inject(method = "stopCompileTask", at = @At("HEAD")) private void am$stop(CallbackInfo ci) { Sections.release(compiledChunk); }
    @Inject(method = "setNeedsUpdate", at = @At("RETURN")) private void am$mark(boolean now, CallbackInfo ci) { Sections.marks++; }
}
