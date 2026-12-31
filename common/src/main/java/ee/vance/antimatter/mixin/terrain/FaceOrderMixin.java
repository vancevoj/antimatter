package ee.vance.antimatter.mixin.terrain;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.SectionBufferBuilder;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.modern.FaceOrder;
import ee.vance.antimatter.modern.Undersides;
import ee.vance.antimatter.modern.WaterSheets;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** A finished section layer: its faces are put together by the side they look to, still water becomes one sheet. */
@Mixin(SectionBufferBuilder.class)
public abstract class FaceOrderMixin {
    @Shadow @Final private ChunkSectionLayer layer;
    @Shadow @Final private ByteBufferBuilder buffer;

    @ModifyReturnValue(method = "build", at = @At("RETURN"))
    private MeshData antimatter$sides(MeshData mesh) {
        if (mesh == null) return null;
        boolean skip = Feature.TERRAIN_FACE_SKIP.on();
        try {
            if (skip) FaceOrder.sort(mesh, layer);
        } catch (Throwable t) {
            Guard.fail(Feature.TERRAIN_FACE_SKIP, t);
        }
        try {
            mesh = WaterSheets.join(mesh, layer, buffer);
        } catch (Throwable t) {
            Guard.fail(Feature.WATER_SHEETS, t);
        }
        try {
            if (skip && layer == ChunkSectionLayer.TRANSLUCENT) mesh.antimatter$undersides = Undersides.of(mesh, layer);
        } catch (Throwable t) {
            Guard.fail(Feature.TERRAIN_FACE_SKIP, t);
        }
        return mesh;
    }
}
