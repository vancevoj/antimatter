package ee.vance.antimatter.mixin.mesher;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.VertexSorting;
import ee.vance.antimatter.mesher.Mesher;
import ee.vance.antimatter.modern.Cube;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.core.SectionPos;
import net.neoforged.neoforge.client.event.AddSectionGeometryEvent;
import org.spongepowered.asm.mixin.Mixin;

import java.util.List;

/** terrain.mesher: a section is built with its blocks and their light in arrays (see {@link Cube}). NeoForge's sections may carry geometry of other mods. */
@Mixin(SectionCompiler.class)
abstract class CompilerCubeMixin {
    @WrapMethod(method = "compile(Lnet/minecraft/core/SectionPos;Lnet/minecraft/client/renderer/chunk/RenderSectionRegion;Lcom/mojang/blaze3d/vertex/VertexSorting;Lnet/minecraft/client/renderer/SectionBufferBuilderPack;Ljava/util/List;)Lnet/minecraft/client/renderer/chunk/SectionCompiler$Results;")
    private SectionCompiler.Results antimatter$cube(SectionPos at, RenderSectionRegion region, VertexSorting sorting, SectionBufferBuilderPack buffers, List<AddSectionGeometryEvent.AdditionalSectionRenderer> more, Operation<SectionCompiler.Results> game) {
        // what a mod adds to a section goes between the blocks and the sorting: such a section is NeoForge's
        if (Mesher.OWN && more.isEmpty()) return Mesher.compile((SectionCompiler) (Object) this, at, region, sorting, buffers, () -> game.call(at, region, sorting, buffers, more));
        return Cube.with(at, region, () -> game.call(at, region, sorting, buffers, more));
    }
}
