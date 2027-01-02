package rip.antimatter.mixin.shading;

import rip.antimatter.shading.Pack;
import rip.antimatter.shading.Shaders;
import net.minecraft.block.material.Material;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.init.MobEffects;
import net.minecraft.util.BlockRenderLayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityRenderer.class)
abstract class WorldPassMixin {
    @Shadow @org.spongepowered.asm.mixin.Final private int[] lightmapColors;
    @Shadow @org.spongepowered.asm.mixin.Final private net.minecraft.client.renderer.texture.DynamicTexture lightmapTexture;
    @Shadow private boolean renderHand;
    @Shadow private void renderHand(float t, int pass) { throw new AssertionError(); }
    @Shadow private float getNightVisionBrightness(EntityLivingBase entity, float partial) { throw new AssertionError(); }

    @Redirect(method = "updateCameraAndRender", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/EntityRenderer;renderWorld(FJ)V"))
    private void am$world(EntityRenderer renderer, float partial, long limit) {
        Minecraft mc = Minecraft.getMinecraft();
        if (rip.antimatter.scale.FrameGen.generate(mc, partial)) {
            renderer.getMouseOver(partial);
            if (renderHand) {
                net.minecraft.client.renderer.GlStateManager.clear(256);
                renderHand(partial, 2);
            }
            return;
        }
        rip.antimatter.scale.RenderScale.begin(mc, partial);
        try { renderer.renderWorld(partial, limit); }
        finally { rip.antimatter.scale.RenderScale.finish(); }
    }

    @Unique private static void am$bounds(float[] uv, TextureAtlasSprite s) {
        uv[0] = s.getMinU(); uv[1] = s.getMinV();
        uv[2] = s.getMaxU(); uv[3] = s.getMaxV();
    }

    @Inject(method = "renderWorldPass", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/EntityRenderer;setupCameraTransform(FI)V", shift = At.Shift.AFTER))
    private void am$prepare(int pass, float t, long until, CallbackInfo ci) {
        rip.antimatter.scale.FrameGen.camera(t);
        Pack p = Shaders.enabled();
        if (p == null) return;
        try {
            Minecraft mc = Minecraft.getMinecraft();
            Entity eye = mc.getRenderViewEntity();
            if (eye == null || mc.world == null || mc.gameSettings.anaglyph) return;
            int dimension = 0;
            if (!mc.world.provider.isSurfaceWorld()) {
                // Other providers can supply their own sky and lighting.
                Class<?> type = mc.world.provider.getClass();
                if (type == net.minecraft.world.WorldProviderHell.class) dimension = -1;
                else if (type == net.minecraft.world.WorldProviderEnd.class) dimension = 1;
                else return;
            }
            if (!p.environment(dimension, dimension == 0 && !p.external() ? 0 : lightmapTexture.getGlTextureId())) return;
            p.world = mc.world;
            p.x = eye.lastTickPosX + (eye.posX - eye.lastTickPosX) * t;
            p.y = eye.lastTickPosY + (eye.posY - eye.lastTickPosY) * t;
            p.z = eye.lastTickPosZ + (eye.posZ - eye.lastTickPosZ) * t;
            // A stopped clock has no next tick to interpolate toward. Otherwise
            // the light advances and jumps back twenty times per second.
            boolean movingSun = mc.world.getGameRules().getBoolean("doDaylightCycle");
            p.sunAngle = mc.world.getCelestialAngle(movingSun ? t : 0);
            p.rain = mc.world.getRainStrength(t);
            p.distance = 16 * mc.gameSettings.renderDistanceChunks;
            p.landRange = rip.antimatter.core.Feature.DISTANT_LAND.on() && rip.antimatter.land.Land.visible()
                    ? rip.antimatter.land.Land.range() : 0;
            p.distance = Math.max(p.distance, p.landRange);
            int light = eye.getBrightnessForRender();
            p.blockLight = light & 65535;
            p.skyLight = light >>> 16;
            p.medium = eye.isInsideOfMaterial(Material.WATER) ? 1 : eye.isInsideOfMaterial(Material.LAVA) ? 2 : 0;
            p.nightVision = p.blindness = 0;
            if (eye instanceof EntityLivingBase) {
                EntityLivingBase player = (EntityLivingBase) eye;
                if (player.isPotionActive(MobEffects.NIGHT_VISION)) p.nightVision = getNightVisionBrightness(player, t);
                if (player.isPotionActive(MobEffects.BLINDNESS)) p.blindness = Math.min(1, player.getActivePotionEffect(MobEffects.BLINDNESS).getDuration() / 20f);
            }
            TextureMap atlas = mc.getTextureMapBlocks();
            am$bounds(p.still, atlas.getAtlasSprite("minecraft:blocks/water_still"));
            am$bounds(p.flow, atlas.getAtlasSprite("minecraft:blocks/water_flow"));
            if (p.external()) {
                p.atlas = atlas.getGlTextureId();
                p.dayTime = mc.world.getWorldTime();
                p.brightness = mc.gameSettings.gammaSetting;
                p.thunder = mc.world.getThunderStrength(t);
                p.sneaking = eye.isSneaking();
                p.sprinting = eye.isSprinting();
                p.grounded = eye.onGround;
                net.minecraft.util.math.Vec3d sky = mc.world.getSkyColor(eye, t);
                p.skyRed = (float)sky.x;
                p.skyGreen = (float)sky.y;
                p.skyBlue = (float)sky.z;
                net.minecraft.util.math.BlockPos pos = new net.minecraft.util.math.BlockPos(p.x, p.y, p.z);
                net.minecraft.world.biome.Biome biome = mc.world.getBiome(pos);
                p.biome = net.minecraft.world.biome.Biome.getIdForBiome(biome);
                p.temperature = biome.getTemperature(pos);
                p.rainfall = biome.getRainfall();
                net.minecraft.item.ItemStack held = mc.player.getHeldItemMainhand();
                p.heldItem = -1;
                p.heldLight = 0;
                p.itemName = null;
                if (!held.isEmpty()) {
                    net.minecraft.item.Item item = held.getItem();
                    p.heldItem = net.minecraft.item.Item.getIdFromItem(item);
                    p.itemName = String.valueOf(net.minecraft.item.Item.REGISTRY.getNameForObject(item));
                    net.minecraft.block.Block block = net.minecraft.block.Block.getBlockFromItem(item);
                    if (block != null) p.heldLight = block.getLightValue(block.getDefaultState());
                }
            }
            Shaders.begin(dimension == 0);
        } catch (LinkageError | Exception failure) { Shaders.fail(failure); }
    }

    @Redirect(method = "renderWorldPass", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/RenderGlobal;renderBlockLayer(Lnet/minecraft/util/BlockRenderLayer;DILnet/minecraft/entity/Entity;)I"))
    private int am$layer(RenderGlobal renderer, BlockRenderLayer layer, double t, int pass, Entity eye) {
        if (layer == BlockRenderLayer.SOLID && rip.antimatter.core.Feature.DISTANT_LAND.on()) {
            rip.antimatter.land.Land.light(lightmapColors);
            rip.antimatter.land.Land.draw(Minecraft.getMinecraft(), eye, t);
        }
        if (!Shaders.active()) return renderer.renderBlockLayer(layer, t, pass, eye);
        Shaders.terrain(layer == BlockRenderLayer.TRANSLUCENT, layer.ordinal());
        try { return renderer.renderBlockLayer(layer, t, pass, eye); }
        finally { Shaders.endTerrain(); }
    }

    @Inject(method = "renderWorldPass", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/EntityRenderer;renderRainSnow(F)V"))
    private void am$rain(CallbackInfo ci) { Shaders.stage("gbuffers_weather", 21); }

    @Inject(method = "renderWorldPass", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/EntityRenderer;renderRainSnow(F)V", shift = At.Shift.AFTER))
    private void am$rainDone(CallbackInfo ci) { Shaders.stage(null, 0); }

    // A file pack can draw the hand into the world image, then compose before
    // the vanilla overlays. Generated frames keep the hand outside the capture.
    @ModifyArg(method = "renderWorldPass", index = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/GlStateManager;clear(I)V", ordinal = 1))
    private int am$beforeHand(int mask) {
        if (Shaders.fileActive() && !rip.antimatter.core.Feature.FRAMEGEN.on()) {
            Shaders.stage("gbuffers_hand", 16);
            if (Shaders.fileActive()) return mask & ~256;
        }
        Shaders.finish();
        rip.antimatter.scale.RenderScale.finish();
        return mask;
    }

    @Inject(method = "renderHand(FI)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/ItemRenderer;renderOverlays(F)V"), require = 0)
    private void am$overlays(CallbackInfo ci) {
        if (!Shaders.fileActive()) return;
        Shaders.finish();
        rip.antimatter.scale.RenderScale.finish();
    }

    @Inject(method = "renderWorldPass", at = @At("RETURN"))
    private void am$afterWorld(int pass, float t, long until, CallbackInfo ci) {
        Shaders.finish();
        rip.antimatter.scale.RenderScale.finish();
    }
}
