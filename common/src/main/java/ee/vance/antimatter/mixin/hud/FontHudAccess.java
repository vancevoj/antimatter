package ee.vance.antimatter.mixin.hud;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.font.FontSet;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** The FPS overlay looks its glyphs up itself (no string decomposition, no per-frame objects). */
@Mixin(Font.class)
public interface FontHudAccess {
    @Invoker("getFontSet")
    FontSet antimatter$hudFontSet(ResourceLocation font);
}
