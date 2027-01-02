package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.renderer.EntityRenderer;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.client.Minecraft;
import rip.antimatter.frame.Pictures;

@Mixin(EntityRenderer.class)
abstract class WorldPicture {
    @Unique private java.lang.ref.WeakReference<Object> am$iconFor;

    @Inject(method = "updateCameraAndRender", at = @At("RETURN"))
    private void am$icon(CallbackInfo ci) {
        if (!Feature.SHOT_WORK.on()) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.theWorld == null) { am$iconFor = null; return; }
        if ((am$iconFor != null && am$iconFor.get() == mc.theWorld) || mc.currentScreen != null || !mc.isSingleplayer() || mc.thePlayer == null
                || mc.thePlayer.ticksExisted < 60 || mc.getIntegratedServer() == null) return;
        String name = mc.getIntegratedServer().getFolderName();
        if (name == null || name.contains("/") || name.contains("\\") || name.equals("..") || name.equals(".")) return;
        java.io.File folder = new java.io.File(new java.io.File(mc.mcDataDir, "saves"), name);
        java.io.File icon = new java.io.File(folder, "icon.png");
        if (!folder.isDirectory() || icon.exists() || java.nio.file.Files.isSymbolicLink(icon.toPath())) {
            am$iconFor = new java.lang.ref.WeakReference<Object>(mc.theWorld);
        } else if (Pictures.offer(mc, icon)) am$iconFor = new java.lang.ref.WeakReference<Object>(mc.theWorld);
    }
}
