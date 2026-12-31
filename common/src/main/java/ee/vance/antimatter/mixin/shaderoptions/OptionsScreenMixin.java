package ee.vance.antimatter.mixin.shaderoptions;

import ee.vance.antimatter.client.SettingsScreen;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.Supplier;

@Mixin(OptionsScreen.class)
abstract class OptionsScreenMixin {
    @Unique private Button antimatter$packs;

    @Inject(method = "openScreenButton", at = @At("HEAD"), cancellable = true)
    private void antimatter$shortcut(Component title, Supplier<Screen> open, CallbackInfoReturnable<Button> cir) {
        if (title.getContents() instanceof TranslatableContents key && key.getKey().equals("options.telemetry")) {
            antimatter$packs = SettingsScreen.packsButton((Screen) (Object) this, () -> {}, 150);
            if (antimatter$packs != null) cir.setReturnValue(antimatter$packs);
        }
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void antimatter$enablePacks(CallbackInfo ci) {
        // Vanilla applied its telemetry availability and tooltip to the old slot.
        if (antimatter$packs != null) {
            antimatter$packs.active = true;
            antimatter$packs.setTooltip(null);
        }
    }
}
