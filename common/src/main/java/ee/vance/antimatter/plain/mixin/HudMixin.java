package ee.vance.antimatter.plain.mixin;

import ee.vance.antimatter.plain.PlainHooks;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Layers of our own above the game's. */
@Mixin(Hud.class)
abstract class HudMixin {
    @Unique private final List<BiConsumer<GuiGraphicsExtractor, DeltaTracker>> antimatter$top = new ArrayList<>();

    @Inject(method = "<init>", at = @At("RETURN"))
    private void antimatter$layers(CallbackInfo ci) {
        PlainHooks.SETUP.post(new RegisterGuiLayersEvent(antimatter$top::add));
    }

    @Inject(method = "extractRenderState", at = @At("RETURN"))
    private void antimatter$draw(GuiGraphicsExtractor g, CallbackInfo ci) {
        for (var layer : antimatter$top) layer.accept(g, g.deltaTracker());
    }
}
