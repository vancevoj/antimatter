package ee.vance.antimatter.plain.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.VertexSorting;
import ee.vance.antimatter.mesher.Mesher;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.chunk.RenderChunkRegion;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.List;

/** Every section compile goes through the mesher, which calls Forge's own compile on any doubt. */
@Mixin(targets = "net.minecraft.client.renderer.chunk.SectionRenderDispatcher$RenderSection$RebuildTask")
abstract class RebuildMesherMixin {
    @Shadow protected RenderChunkRegion region;
    @Shadow @Final SectionRenderDispatcher.RenderSection this$1;

    @WrapMethod(method = "compile")
    private SectionCompiler.Results antimatter$mesh(float x, float y, float z, SectionBufferBuilderPack pack, Operation<SectionCompiler.Results> original) {
        RenderChunkRegion r = region;
        if (r == null) return original.call(x, y, z, pack);
        region = null;
        r.antimatter$models = ((SectionRenderDispatcher.RenderSection.CompileTask) (Object) this).modelData; // what mods keep for their models, taken when the rebuild was asked for
        BlockPos o = this$1.getOrigin();
        return Mesher.compile(SectionCompiler.get(), SectionPos.of(o), r, VertexSorting.byDistance(x - o.getX(), y - o.getY(), z - o.getZ()), pack, List.of(), a -> {
            region = r; // the game's compile takes it from here and forgets it
            return original.call(x, y, z, (SectionBufferBuilderPack) a[3]);
        });
    }
}
