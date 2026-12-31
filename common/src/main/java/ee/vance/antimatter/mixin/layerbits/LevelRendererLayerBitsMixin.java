package ee.vance.antimatter.mixin.layerbits;

import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.chunks.EmptyLayers;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectLists;
import it.unimi.dsi.fastutil.objects.ObjectListIterator;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Leave layer setup, shader application, cleanup and render stage events intact. Replace only the section walk. */
@Mixin(LevelRenderer.class)
abstract class LevelRendererLayerBitsMixin {
    @Shadow @Final private ObjectArrayList<RenderSection> visibleSections;

    @ModifyVariable(method = "renderSectionLayer", ordinal = 0,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/ShaderInstance;apply()V", shift = At.Shift.AFTER))
    private ObjectListIterator<RenderSection> antimatter$emptyLayer(ObjectListIterator<RenderSection> original,
                                                                  @Local(argsOnly = true) RenderType layer) {
        try {
            if (EmptyLayers.skip(layer, visibleSections)) {
                return ObjectLists.<RenderSection>emptyList().listIterator();
            }
        } catch (Throwable t) {
            Guard.fail(Feature.CHUNK_LAYER_BITS, t);
        }
        return original;
    }
}
