package ee.vance.antimatter.mixin.animtex;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.animtex.AnimTex;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;

import java.util.Collection;

/** Right after a section compiled (same thread, before its mesh can upload): its sprite set grows by what it used. */
@Mixin(targets = "net.minecraft.client.renderer.chunk.SectionRenderDispatcher$RenderSection$RebuildTask")
public abstract class RebuildTaskAnimMixin {
    @WrapOperation(method = "doTask", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher$RenderSection$RebuildTask;compile(FFFLnet/minecraft/client/renderer/SectionBufferBuilderPack;)Lnet/minecraft/client/renderer/chunk/SectionCompiler$Results;"), require = 0)
    private SectionCompiler.Results antimatter$collect(@Coerce Object task, float x, float y, float z, SectionBufferBuilderPack pack, Operation<SectionCompiler.Results> original) {
        boolean outer = AnimTex.beginCompile();
        try {
            return original.call(task, x, y, z, pack);
        } finally {
            AnimTex.endCompile(outer);
        }
    }

    @WrapOperation(method = "doTask", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher$RenderSection;updateGlobalBlockEntities(Ljava/util/Collection;)V"), require = 0)
    private void antimatter$attachSprites(SectionRenderDispatcher.RenderSection section, Collection<?> blockEntities, Operation<Void> original) {
        AnimTex.attach(section);
        original.call(section, blockEntities);
    }
}
