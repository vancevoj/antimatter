package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import rip.antimatter.early.F3Facts;
import net.minecraft.client.gui.GuiOverlayDebug;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.*;

@Mixin(GuiOverlayDebug.class)
abstract class F3 {
    @Inject(method = "getDebugInfoRight", at = @At("RETURN"), cancellable = true)
    private void am$more(CallbackInfoReturnable<List<String>> result) {
        if (!Feature.PROBE.on()) return;
        List<String> lines = new ArrayList<>(result.getReturnValue());
        F3Facts.append(lines);
        result.setReturnValue(lines);
    }
}
