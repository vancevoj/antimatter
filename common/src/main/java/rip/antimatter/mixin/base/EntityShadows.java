package rip.antimatter.mixin.base;

import rip.antimatter.core.Config;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.client.settings.GameSettings;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(Render.class)
abstract class EntityShadows {
    @Redirect(method = "doRenderShadowAndFire", at = @At(value = "FIELD", target = "Lnet/minecraft/client/settings/GameSettings;fancyGraphics:Z"))
    private boolean am$shadows(GameSettings o) { return Boolean.parseBoolean(Config.text("entityShadows", String.valueOf(o.fancyGraphics))); }
}
