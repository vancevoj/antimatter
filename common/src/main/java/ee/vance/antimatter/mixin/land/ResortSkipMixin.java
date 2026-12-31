package ee.vance.antimatter.mixin.land;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.MeshData;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.modern.WaterOrder;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.chunk.TranslucencyPointOfView;
import net.minecraft.core.SectionPos;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import com.llamalad7.mixinextras.sugar.Local;

/** terrain.sortSkip: water whose order cannot have changed is not sorted again. */
@Mixin(LevelRenderer.class)
public abstract class ResortSkipMixin {
    @WrapOperation(method = "scheduleResort", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher$RenderSection;resortTransparency()V"))
    private void antimatter$unchanged(SectionRenderDispatcher.RenderSection section, Operation<Void> game, @Local(argsOnly = true) Vec3 camera) {
        if (Feature.TERRAIN_SORT_SKIP.on() && section.getSectionMesh() instanceof CompiledSectionMesh m) {
            MeshData.SortState s = m.getTransparencyState();
            long node = section.getSectionNode();
            if (s != null && WaterOrder.at(SectionPos.of(node), camera).covered(s)) {
                m.setTranslucencyPointOfView(TranslucencyPointOfView.of(camera, node));
                return;
            }
        }
        game.call(section);
    }
}
