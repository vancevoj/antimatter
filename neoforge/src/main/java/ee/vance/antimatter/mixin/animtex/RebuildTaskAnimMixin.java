package ee.vance.antimatter.mixin.animtex;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.VertexSorting;
import ee.vance.antimatter.animtex.AnimTex;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.chunk.RenderChunkRegion;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.SectionPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Collection;
import java.util.List;

/** Right after a section compiled (same thread, before its mesh can upload): its sprite set grows by what it used. */
@Mixin(targets = "net.minecraft.client.renderer.chunk.SectionRenderDispatcher$RenderSection$RebuildTask")
public abstract class RebuildTaskAnimMixin {
    // Observe the call, including compilers that can return without invoking
    // the original method. No capture means no certificate for a new mesh.
    @WrapOperation(method = "doTask", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/chunk/SectionCompiler;compile(Lnet/minecraft/core/SectionPos;Lnet/minecraft/client/renderer/chunk/RenderChunkRegion;Lcom/mojang/blaze3d/vertex/VertexSorting;Lnet/minecraft/client/renderer/SectionBufferBuilderPack;Ljava/util/List;)Lnet/minecraft/client/renderer/chunk/SectionCompiler$Results;"), require = 0)
    private SectionCompiler.Results antimatter$collect(SectionCompiler compiler, SectionPos pos, RenderChunkRegion region, VertexSorting sorting, SectionBufferBuilderPack pack,
                                                        List<net.neoforged.neoforge.client.event.AddSectionGeometryEvent.AdditionalSectionRenderer> extra,
                                                        Operation<SectionCompiler.Results> original) {
        boolean outer = AnimTex.beginCompile();
        try {
            return original.call(compiler, pos, region, sorting, pack, extra);
        } finally {
            AnimTex.endCompile(outer);
        }
    }

    // require = 0: optional by design. Without it no section gets a sprite set, so every visible section counts as
    // unknown and nothing is ever held (the feature falls back to vanilla uploads). Also, another group's WrapMethod on
    // doTask moves this call into a synthetic method, which the structural audit cannot follow.
    @WrapOperation(method = "doTask", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher$RenderSection;updateGlobalBlockEntities(Ljava/util/Collection;)V"), require = 0)
    private void antimatter$attachSprites(SectionRenderDispatcher.RenderSection section, Collection<?> blockEntities, Operation<Void> original) {
        AnimTex.attach(section);
        original.call(section, blockEntities);
    }
}
