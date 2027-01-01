package ee.vance.antimatter.mixin.shading;

import ee.vance.antimatter.shading.Pack;
import ee.vance.antimatter.shading.Shaders;
import net.minecraft.block.material.Material;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.potion.Potion;
import net.minecraft.entity.player.EntityPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityRenderer.class)
abstract class WorldPassMixin {
    @Shadow private float getNightVisionBrightness(EntityPlayer entity, float partial) { throw new AssertionError(); }

    @Unique private static void am$bounds(float[] uv, TextureAtlasSprite s) {
        uv[0] = s.getMinU(); uv[1] = s.getMinV();
        uv[2] = s.getMaxU(); uv[3] = s.getMaxV();
    }

    @Inject(method = "renderWorld", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/EntityRenderer;setupCameraTransform(FI)V", shift = At.Shift.AFTER))
    private void am$prepare(float t, long until, CallbackInfo ci) {
        Pack p = Shaders.enabled();
        if (p == null) return;
        try {
            Minecraft mc = Minecraft.getMinecraft();
            EntityLivingBase eye = mc.renderViewEntity;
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
            if (eye instanceof EntityPlayer && eye.isPotionActive(Potion.nightVision))
                p.nightVision = getNightVisionBrightness((EntityPlayer) eye, t);
            if (eye.isPotionActive(Potion.blindness))
                p.blindness = Math.min(1, eye.getActivePotionEffect(Potion.blindness).getDuration() / 20f);
            TextureMap atlas = mc.getTextureMapBlocks();
            am$bounds(p.still, atlas.getAtlasSprite("water_still"));
            am$bounds(p.flow, atlas.getAtlasSprite("water_flow"));
            Shaders.begin();
        } catch (LinkageError | Exception failure) { Shaders.fail(failure); }
    }

    @Redirect(method = "renderWorld", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/RenderGlobal;sortAndRender(Lnet/minecraft/entity/EntityLivingBase;ID)I"))
    private int am$layer(RenderGlobal renderer, EntityLivingBase eye, int layer, double t) {
        if (!Shaders.active()) return renderer.sortAndRender(eye, layer, t);
        Shaders.terrain(layer == 1);
        try { return renderer.sortAndRender(eye, layer, t); }
        finally { Shaders.endTerrain(); }
    }

    // The hand clears world depth. Zoomed views skip this call entirely.
    @Inject(method = "renderWorld", at = @At(value = "INVOKE",
            target = "Lorg/lwjgl/opengl/GL11;glClear(I)V", ordinal = 1, remap = false))
    private void am$beforeHand(float t, long until, CallbackInfo ci) { Shaders.finish(); }

    @Inject(method = "renderWorld", at = @At("RETURN"))
    private void am$afterWorld(float t, long until, CallbackInfo ci) { Shaders.finish(); }
}
