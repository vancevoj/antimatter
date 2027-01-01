package ee.vance.antimatter.mixin.clouds;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.fx.Clouds;
import ee.vance.antimatter.gl.GL;
import org.lwjgl.opengl.GLContext;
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
    @Shadow private net.minecraft.client.Minecraft mc;
    @Shadow @Final private TextureManager renderEngine;
    @Shadow @Final private static ResourceLocation locationCloudsPng;
    @Shadow private int cloudTickCounter;

    @Inject(method = "renderCloudsFancy", at = @At("HEAD"), cancellable = true)
    private void am$clouds(float partial, CallbackInfo ci) {
        if (mc.gameSettings.anaglyph || !Feature.CLOUDS.on() || !GLContext.getCapabilities().OpenGL15) return;
        ci.cancel();
        GL.glDisable(2884);
        net.minecraft.entity.Entity view = mc.renderViewEntity;
        double x = view.prevPosX + (view.posX - view.prevPosX) * partial;
        double y = view.lastTickPosY + (view.posY - view.lastTickPosY) * partial;
        double z = view.prevPosZ + (view.posZ - view.prevPosZ) * partial;
        double cx = (x + (double) (cloudTickCounter + partial) * 0.03F) / 12, cz = z / 12 + 0.33F;
        float height = theWorld.provider.getCloudHeight() - (float) y + 0.33F;
        cx -= MathHelper.floor_double(cx / 2048) * 2048;
        cz -= MathHelper.floor_double(cz / 2048) * 2048;
        renderEngine.bindTexture(locationCloudsPng);
        GL.glEnable(3042);
        GL.glBlendFuncSeparate(770, 771, 1, 0);
        Vec3 c = theWorld.getCloudColour(partial);
        float u = MathHelper.floor_double(cx) * 0.00390625F, v = MathHelper.floor_double(cz) * 0.00390625F, fx = (float) (cx - MathHelper.floor_double(cx)), fz = (float) (cz - MathHelper.floor_double(cz));
        GL.glScalef(12, 1, 12);
        GL.glColorMask(false, false, false, false); // first only the depth, so that no side shines through another
        Clouds.draw(fx, height, fz, u, v, (float) c.xCoord, (float) c.yCoord, (float) c.zCoord);
        GL.glColorMask(true, true, true, true);
        Clouds.draw(fx, height, fz, u, v, (float) c.xCoord, (float) c.yCoord, (float) c.zCoord);
        GL.glColor4f(1, 1, 1, 1);
        GL.glDisable(3042);
        GL.glEnable(2884);
    }
}
