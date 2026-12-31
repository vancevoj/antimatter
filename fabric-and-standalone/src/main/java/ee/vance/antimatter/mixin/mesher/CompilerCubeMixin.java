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
import org.spongepowered.asm.mixin.Mixin;

/** terrain.mesher: a section is built with its blocks and their light in arrays (see {@link Cube}). */
@Mixin(SectionCompiler.class)
abstract class CompilerCubeMixin {
    @WrapMethod(method = "compile")
    private SectionCompiler.Results antimatter$cube(SectionPos at, RenderSectionRegion region, VertexSorting sorting, SectionBufferBuilderPack buffers, Operation<SectionCompiler.Results> game) {
        if (Mesher.OWN) return Mesher.compile((SectionCompiler) (Object) this, at, region, sorting, buffers, () -> game.call(at, region, sorting, buffers));
        return Cube.with(at, region, () -> game.call(at, region, sorting, buffers));
    }
}
