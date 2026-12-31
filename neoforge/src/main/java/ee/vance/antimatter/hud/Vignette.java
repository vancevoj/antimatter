package ee.vance.antimatter.hud;

import com.mojang.blaze3d.systems.RenderSystem;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.ForeignPatches;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;

import java.util.Locale;
import java.util.Optional;

/**
 * {@code gui.vignetteSkip} (T1): fancy graphics darken the screen every frame with a full-screen vignette, a blend of
 * destination times one minus (texture times vignette brightness). Vanilla's brightness eases toward one minus the light
 * level by 1% a tick, so after a few minutes in full light it sticks at a subnormal (7.0E-44) that acts as 0: the colour each pixel gets is then the colour
 * it had (dst * (1 - 0) + src * 0), and the draw only costs a full screen of fill. At 0 or a subnormal (and outside the world
 * border warning, which tints) the draw is left out; the shader and texture it would have set are still set. The main
 * target's alpha, which vanilla's draw sets to the texture's and nothing on screen shows, is left as it was. Steps aside
 * when another mod patches the vignette or a resource pack replaces the position-texture shader.
 */
public final class Vignette {
    private static final ResourceLocation[] SHADER_FILES = {
            ResourceLocation.withDefaultNamespace("shaders/core/position_tex.json"),
            ResourceLocation.withDefaultNamespace("shaders/core/position_tex.vsh"),
            ResourceLocation.withDefaultNamespace("shaders/core/position_tex.fsh")};
    private static boolean prepared;
    private static boolean usable;
    private static Object shaderOf;
    private static boolean shaderVanilla;
    private static long skipped;
    private static long drawn;

    private Vignette() {
    }

    /** The vignette's draw changes no colour (vanilla set the shader colour to black just before). */
    public static boolean noOp() {
        if (!Feature.GUI_VIGNETTE.on()) {
            return false;
        }
        if (!prepared) {
            prepared = true;
            String foreign = ForeignPatches.touching("net/minecraft/client/gui/Gui", "renderVignette");
            if (foreign != null) {
                Guard.disable(Feature.GUI_VIGNETTE, "other mods patch the vignette: " + foreign);
                return false;
            }
            usable = true;
        }
        if (!usable) {
            return false;
        }
        float[] c = RenderSystem.getShaderColor();
        if (!dark(c[0], true) || !dark(c[1], true) || !dark(c[2], true)) {
            drawn++;
            return false;
        }
        return stockPositionTexture();
    }

    /**
     * A shader colour channel that leaves the destination as it was. The blend is dst * (1 - tex * c) with tex in [0, 1].
     * Any |c| below {@link Float#MIN_NORMAL} gives a product below it too: a GPU that flushes denormals makes it 0, one
     * that keeps it gets 1 - p == 1.0f in fp32 (and in any narrower blend format), and the unorm8 target stores
     * round(p * 255) == 0, so every channel is written back unchanged, as for an exact 0. NaN is never dark.
     */
    static boolean dark(float c, boolean subnormalZero) {
        return subnormalZero ? Math.abs(c) < Float.MIN_NORMAL : c == 0.0f;
    }

    /** Check the source of the game's position and texture program once per reload. */
    public static boolean stockPositionTexture() {
        net.minecraft.client.renderer.ShaderInstance current = net.minecraft.client.renderer.GameRenderer.getPositionTexShader();
        if (current == null) return false;
        if (current != shaderOf) { // a shader reload: look at where the shader comes from again
            shaderOf = current;
            shaderVanilla = vanillaShader();
        }
        return shaderVanilla;
    }

    private static boolean vanillaShader() {
        for (ResourceLocation loc : SHADER_FILES) {
            Optional<Resource> r = Minecraft.getInstance().getResourceManager().getResource(loc);
            if (r.isEmpty() || !"vanilla".equals(r.get().sourcePackId())) {
                Log.info("Position texture check: " + loc + " comes from " + r.map(Resource::sourcePackId).orElse("nowhere") + ", vanilla draws it");
                return false;
            }
        }
        return true;
    }

    public static void skipped() {
        skipped++;
    }

    public static String stats() {
        return String.format(Locale.ROOT, "vignette skip %s: %d full-screen draws left out (brightness %s), %d drawn",
                Feature.GUI_VIGNETTE.on() ? "on" : "off", skipped, "0 or subnormal", drawn);
    }
}
