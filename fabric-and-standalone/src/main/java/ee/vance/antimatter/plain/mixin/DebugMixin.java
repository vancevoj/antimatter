package ee.vance.antimatter.plain.mixin;

import ee.vance.antimatter.plain.PlainHooks;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.gui.components.DebugScreenOverlay;
import net.neoforged.neoforge.client.event.CustomizeGuiOverlayEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.ArrayList;
import java.util.List;

@Mixin(DebugScreenOverlay.class)
abstract class DebugMixin {
    @ModifyReturnValue(method = "getSystemInformation", at = @At("RETURN"))
    private List<String> antimatter$lines(List<String> right) { return PlainHooks.post(new CustomizeGuiOverlayEvent.DebugText(new ArrayList<>(), new ArrayList<>(right))).getRight(); }
}
