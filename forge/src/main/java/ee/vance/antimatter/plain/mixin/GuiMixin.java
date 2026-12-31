package ee.vance.antimatter.plain.mixin;

import ee.vance.antimatter.plain.FrameClock;
import ee.vance.antimatter.plain.PlainHooks;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.LayeredDraw;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Antimatter's displays over the game's own. */
@Mixin(net.minecraftforge.client.gui.overlay.ForgeGui.class)
abstract class GuiMixin {
    @Unique private final LayeredDraw antimatter$layers = new LayeredDraw();

    @Inject(method = "<init>", at = @At("RETURN"))
    private void antimatter$register(CallbackInfo ci) { PlainHooks.SETUP.post(new RegisterGuiLayersEvent(antimatter$layers::add)); }

    @Inject(method = "render", at = @At("RETURN"))
    private void antimatter$draw(GuiGraphics g, float partialTick, CallbackInfo ci) { antimatter$layers.render(g, FrameClock.INSTANCE); }
}
