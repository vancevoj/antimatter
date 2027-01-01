package ee.vance.antimatter.mixin.clouds;

import ee.vance.antimatter.fx.Clouds;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RenderGlobal.class)
abstract class RenderGlobalMixin {
    @Shadow private WorldClient world;
    @Shadow @Final private TextureManager renderEngine;
    @Shadow @Final private static ResourceLocation CLOUDS_TEXTURES;
    @Shadow private int cloudTickCounter;

    @Inject(method = "renderCloudsFancy", at = @At("HEAD"), cancellable = true)
    private void am$clouds(float partial, int pass, double x, double y, double z, CallbackInfo ci) {
        if (pass != 2) return; // red and blue glasses
        ci.cancel();
        GlStateManager.disableCull();
        double cx = (x + (double) (cloudTickCounter + partial) * 0.03F) / 12, cz = z / 12 + 0.33F;
        float height = world.provider.getCloudHeight() - (float) y + 0.33F;
        cx -= MathHelper.floor(cx / 2048) * 2048;
        cz -= MathHelper.floor(cz / 2048) * 2048;
        renderEngine.bindTexture(CLOUDS_TEXTURES);
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA, GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ZERO);
        Vec3d c = world.getCloudColour(partial);
        float u = MathHelper.floor(cx) * 0.00390625F, v = MathHelper.floor(cz) * 0.00390625F, fx = (float) (cx - MathHelper.floor(cx)), fz = (float) (cz - MathHelper.floor(cz));
        GlStateManager.scale(12, 1, 12);
        GlStateManager.colorMask(false, false, false, false); // first only the depth, so that no side shines through another
        Clouds.draw(fx, height, fz, u, v, (float) c.x, (float) c.y, (float) c.z);
        GlStateManager.colorMask(true, true, true, true);
        Clouds.draw(fx, height, fz, u, v, (float) c.x, (float) c.y, (float) c.z);
        GlStateManager.resetColor();
        GlStateManager.color(1, 1, 1, 1);
        GlStateManager.disableBlend();
        GlStateManager.enableCull();
    }
}
