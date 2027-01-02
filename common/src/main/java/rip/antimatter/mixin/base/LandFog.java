package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import rip.antimatter.land.Land;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.block.material.Material;
import net.minecraft.init.MobEffects;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityRenderer.class)
abstract class LandFog {
    @Inject(method = "setupFog", at = @At("RETURN"))
    private void am$distance(int mode, float partial, CallbackInfo ci) {
        if (mode != 0 || !Feature.DH_BLEND.on() || !Feature.DISTANT_LAND.on() || !Land.visible()) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.player == null || mc.player.isPotionActive(MobEffects.BLINDNESS) || mc.player.isInsideOfMaterial(Material.WATER)
                || mc.player.isInsideOfMaterial(Material.LAVA) || mc.player.dimension != 1 && mc.ingameGUI.getBossOverlay().shouldCreateFog()) return;
        float limit = mc.player.dimension == -1 ? Math.min(280, Land.range()) : Land.range();
        int percent = rip.antimatter.early.GameOptions.integer("land.fog", 100, 0, 200);
        GlStateManager.setFogStart(limit * rip.antimatter.land.LandWish.fogStart(.16F, percent));
        GlStateManager.setFogEnd(limit * rip.antimatter.land.LandWish.fogEnd(percent));
    }
}
