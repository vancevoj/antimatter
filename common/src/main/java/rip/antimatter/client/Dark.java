package rip.antimatter.client;

import rip.antimatter.core.Feature;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.resources.IResource;
import net.minecraft.util.ResourceLocation;

/** Separate menu plates built from the active resource pack. Font, icons and world textures stay untouched. */
public final class Dark {
    private static final Map<ResourceLocation, DynamicTexture> panels = new HashMap<>();

    private Dark() {}
    public static boolean panel(ResourceLocation key) {
        if (!Feature.THEME_GAME.on() || !"minecraft".equals(key.getNamespace())) return false;
        String path = key.getPath();
        if (!path.startsWith("textures/gui/") || !path.endsWith(".png")) return false;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.currentScreen == null || !mc.isCallingFromMinecraftThread()) return false;
        if (!panels.containsKey(key)) {
            String name = path.substring(13, path.length() - 4);
            panels.put(key, Dye.picture(name) ? make(mc, key, name) : null);
        }
        DynamicTexture panel = panels.get(key);
        if (panel == null) return false;
        GlStateManager.bindTexture(panel.getGlTextureId());
        return true;
    }

    private static DynamicTexture make(Minecraft mc, ResourceLocation key, String name) {
        try (IResource res = mc.getResourceManager().getResource(key);
             InputStream stream = res.getInputStream()) {
            BufferedImage image = ImageIO.read(stream);
            if (image == null) return null;
            int w = image.getWidth(), h = image.getHeight();
            if ((long) w * h > 4194304) return null;
            int[] pixels = image.getRGB(0, 0, w, h, null, 0, w);
            if (!Dye.dye(name, pixels, w, h)) return null;
            DynamicTexture panel = new DynamicTexture(w, h);
            System.arraycopy(pixels, 0, panel.getTextureData(), 0, pixels.length);
            panel.updateDynamicTexture();
            return panel;
        } catch (Exception problem) {
            return null;
        }
    }
    public static void reload() {
        for (DynamicTexture panel : panels.values()) if (panel != null) panel.deleteGlTexture();
        panels.clear();
    }
}
