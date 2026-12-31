package ee.vance.antimatter.mixin.lessgarbage;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.frame.CameraFog;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphics;
import net.neoforged.neoforge.client.gui.GuiLayerManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.List;

/**
 * frame.lessGarbage: while nothing listens to NeoForge's per-layer HUD events, the layers draw without building a Pre
 * and a Post event for each (about 25 layers, 50 events a frame). Same layers, same order, same pose steps.
 */
@Mixin(GuiLayerManager.class)
public abstract class GuiLayersSilentMixin {
    @Shadow
    @Final
    private List<GuiLayerManager.NamedLayer> layers;

    @WrapMethod(method = "renderInner", remap = false)
    private void antimatter$layers(GuiGraphics graphics, DeltaTracker delta, Operation<Void> original) {
        if (!CameraFog.silentLayers(this.layers, graphics, delta)) {
            original.call(graphics, delta);
        }
    }
}
