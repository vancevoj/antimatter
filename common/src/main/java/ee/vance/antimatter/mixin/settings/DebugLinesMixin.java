package ee.vance.antimatter.mixin.settings;

import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.client.F3;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.DebugScreenOverlay;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.List;

/** Antimatter's own section in the right column of the debug screen; all other lines stay the game's. */
@Mixin(DebugScreenOverlay.class)
abstract class DebugLinesMixin {
    @Shadow @Final private Font font;

    @ModifyVariable(method = "renderLines", at = @At("HEAD"), argsOnly = true)
    private List<String> antimatter$section(List<String> lines, @Local(argsOnly = true) GuiGraphics g, @Local(argsOnly = true) boolean left) {
        return left ? lines : F3.section(g, font, lines);
    }
}
