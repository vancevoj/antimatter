package ee.vance.antimatter.mixin.clouds;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.fx.Clouds;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RenderGlobal.class)
abstract class RenderGlobalMixin {
    @Shadow private WorldClient theWorld;
    @Shadow @Final private net.minecraft.client.Minecraft mc;
    @Shadow @Final private TextureManager renderEngine;
    @Shadow @Final private static ResourceLocation locationCloudsPng;
    @Shadow private int cloudTickCounter;

    @Inject(method = "renderCloudsFancy", at = @At("HEAD"), cancellable = true)
    private void am$clouds(float partial, int pass, CallbackInfo ci) {
        if (pass != 2 || !Feature.CLOUDS.on()) return;
        ci.cancel();
        GlStateManager.disableCull();
        net.minecraft.entity.Entity view = mc.getRenderViewEntity();
        double x = view.prevPosX + (view.posX - view.prevPosX) * partial;
        double y = view.lastTickPosY + (view.posY - view.lastTickPosY) * partial;
        double z = view.prevPosZ + (view.posZ - view.prevPosZ) * partial;
        double cx = (x + (double) (cloudTickCounter + partial) * 0.03F) / 12, cz = z / 12 + 0.33F;
        float height = theWorld.provider.getCloudHeight() - (float) y + 0.33F;
        cx -= MathHelper.floor_double(cx / 2048) * 2048;
        cz -= MathHelper.floor_double(cz / 2048) * 2048;
        renderEngine.bindTexture(locationCloudsPng);
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
        Vec3 c = theWorld.getCloudColour(partial);
        float u = MathHelper.floor_double(cx) * 0.00390625F, v = MathHelper.floor_double(cz) * 0.00390625F, fx = (float) (cx - MathHelper.floor_double(cx)), fz = (float) (cz - MathHelper.floor_double(cz));
        GlStateManager.scale(12, 1, 12);
        GlStateManager.colorMask(false, false, false, false); // first only the depth, so that no side shines through another
        Clouds.draw(fx, height, fz, u, v, (float) c.xCoord, (float) c.yCoord, (float) c.zCoord);
        GlStateManager.colorMask(true, true, true, true);
        Clouds.draw(fx, height, fz, u, v, (float) c.xCoord, (float) c.yCoord, (float) c.zCoord);
        GlStateManager.resetColor();
        GlStateManager.color(1, 1, 1, 1);
        GlStateManager.disableBlend();
        GlStateManager.enableCull();
    }
}
