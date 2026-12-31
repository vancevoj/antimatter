package ee.vance.antimatter.mixin.shading;

import ee.vance.antimatter.shading.Pack;
import ee.vance.antimatter.shading.Shaders;
import net.minecraft.block.material.Material;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.potion.Potion;
import net.minecraft.util.EnumWorldBlockLayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityRenderer.class)
abstract class WorldPassMixin {
    @Shadow private float getNightVisionBrightness(EntityLivingBase entity, float partial) { throw new AssertionError(); }

    @Unique private static void am$bounds(float[] uv, TextureAtlasSprite s) {
        uv[0] = s.getMinU(); uv[1] = s.getMinV();
        uv[2] = s.getMaxU(); uv[3] = s.getMaxV();
    }

    @Inject(method = "renderWorldPass", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/EntityRenderer;setupCameraTransform(FI)V", shift = At.Shift.AFTER))
    private void am$prepare(int pass, float t, long until, CallbackInfo ci) {
        Pack p = Shaders.enabled();
        if (p == null) return;
        try {
            Minecraft mc = Minecraft.getMinecraft();
            Entity eye = mc.getRenderViewEntity();
            if (eye == null || mc.theWorld == null || mc.gameSettings.anaglyph || !mc.theWorld.provider.isSurfaceWorld()) return;
            p.world = mc.theWorld;
            p.x = eye.lastTickPosX + (eye.posX - eye.lastTickPosX) * t;
            p.y = eye.lastTickPosY + (eye.posY - eye.lastTickPosY) * t;
            p.z = eye.lastTickPosZ + (eye.posZ - eye.lastTickPosZ) * t;
            p.sunAngle = mc.theWorld.getCelestialAngle(t);
            p.rain = mc.theWorld.getRainStrength(t);
            p.distance = 16 * mc.gameSettings.renderDistanceChunks;
            int light = eye.getBrightnessForRender(t);
            p.blockLight = light & 65535;
            p.skyLight = light >>> 16;
            p.medium = eye.isInsideOfMaterial(Material.water) ? 1 : eye.isInsideOfMaterial(Material.lava) ? 2 : 0;
            p.nightVision = p.blindness = 0;
            if (eye instanceof EntityLivingBase) {
                EntityLivingBase player = (EntityLivingBase) eye;
                if (player.isPotionActive(Potion.nightVision)) p.nightVision = getNightVisionBrightness(player, t);
                if (player.isPotionActive(Potion.blindness)) p.blindness = Math.min(1, player.getActivePotionEffect(Potion.blindness).getDuration() / 20f);
            }
            TextureMap atlas = mc.getTextureMapBlocks();
            am$bounds(p.still, atlas.getAtlasSprite("minecraft:blocks/water_still"));
            am$bounds(p.flow, atlas.getAtlasSprite("minecraft:blocks/water_flow"));
            Shaders.begin();
        } catch (LinkageError | Exception failure) { Shaders.fail(failure); }
    }

    @Redirect(method = "renderWorldPass", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/RenderGlobal;renderBlockLayer(Lnet/minecraft/util/EnumWorldBlockLayer;DILnet/minecraft/entity/Entity;)I"))
    private int am$layer(RenderGlobal renderer, EnumWorldBlockLayer layer, double t, int pass, Entity eye) {
        if (!Shaders.active()) return renderer.renderBlockLayer(layer, t, pass, eye);
        Shaders.terrain(layer == EnumWorldBlockLayer.TRANSLUCENT);
        try { return renderer.renderBlockLayer(layer, t, pass, eye); }
        finally { Shaders.endTerrain(); }
    }

    // The hand clears world depth. With the HUD hidden the game can skip this call entirely.
    @Inject(method = "renderWorldPass", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/GlStateManager;clear(I)V", ordinal = 1))
    private void am$beforeHand(int pass, float t, long until, CallbackInfo ci) { Shaders.finish(); }

    @Inject(method = "renderWorldPass", at = @At("RETURN"))
    private void am$afterWorld(int pass, float t, long until, CallbackInfo ci) { Shaders.finish(); }
}
