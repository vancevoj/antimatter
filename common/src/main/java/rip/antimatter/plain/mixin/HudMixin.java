package rip.antimatter.plain.mixin;

import rip.antimatter.plain.PlainHooks;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.Gui;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Layers of our own above the game's. */
@Mixin(Gui.class)
abstract class HudMixin {
    @Unique private final List<BiConsumer<GuiGraphics, DeltaTracker>> antimatter$top = new ArrayList<>();

    @Inject(method = "<init>", at = @At("RETURN"))
    private void antimatter$layers(CallbackInfo ci) {
        PlainHooks.SETUP.post(new RegisterGuiLayersEvent(antimatter$top::add));
    }

    @Inject(method = "render", at = @At("RETURN"))
    private void antimatter$draw(GuiGraphics g, DeltaTracker delta, CallbackInfo ci) {
        for (var layer : antimatter$top) layer.accept(g, delta);
    }
}
