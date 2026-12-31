package ee.vance.antimatter.mixin.land;

import com.mojang.blaze3d.vertex.VertexSorting;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.modern.WaterOrder;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.SectionPos;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** render.sortRadix: the faces of water and glass in a section are sorted by {@link WaterOrder}. */
@Mixin(SectionRenderDispatcher.RenderSection.class)
public abstract class WaterEyeMixin {
    @Inject(method = "createVertexSorting", at = @At("HEAD"), cancellable = true)
    private void antimatter$eye(SectionPos section, Vec3 camera, CallbackInfoReturnable<VertexSorting> ci) {
        if (Feature.SORT_RADIX.on()) ci.setReturnValue(WaterOrder.at(section, camera));
    }
}
