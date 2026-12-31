package ee.vance.antimatter.oled;

import ee.vance.antimatter.api.ShaderBridge;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.util.function.BooleanSupplier;

/** One main camera, one fresh sky proof and one distant renderer call in the same client frame. */
public final class IndoorView {
    private static IndoorView installed;
    private boolean active;
    private boolean seen;
    private boolean hidden;
    private boolean consumed;
    private boolean reported;

    IndoorView() {}

    public static BooleanSupplier install() {
        if (!Feature.INDOOR_LOD.on()) return null;
        try {
            if (installed == null) {
                IndoorView check = new IndoorView();
                NeoForge.EVENT_BUS.addListener(RenderFrameEvent.Pre.class, e -> check.begin());
                NeoForge.EVENT_BUS.addListener(RenderFrameEvent.Post.class, e -> check.end());
                installed = check;
            }
            return installed::beforeRender;
        } catch (Throwable t) {
            Guard.fail(Feature.INDOOR_LOD, t);
            return null;
        }
    }

    /** Called after compileSections, using the same mesh readiness test that the sky uses. */
    public static void decided(LevelRenderer renderer, Camera camera) {
        IndoorView check = installed;
        if (check == null || !check.active) return;
        try {
            var mc = Minecraft.getInstance();
            check.accept(mc.level != null && renderer == mc.levelRenderer && camera == mc.gameRenderer.getMainCamera()
                    && mc.player != null && !mc.player.isSpectator() && Feature.OLED_SKY.on() && OledSky.sealedThisFrame());
        } catch (Throwable t) {
            check.end();
            Guard.fail(Feature.INDOOR_LOD, t);
        }
    }

    private boolean beforeRender() {
        try {
            boolean skip = take() && !ShaderBridge.packActive() && Feature.INDOOR_LOD.on();
            if (skip && !reported) {
                reported = true;
                Log.info("Indoor terrain hidden for a sealed camera");
            }
            return skip;
        } catch (Throwable t) {
            end();
            Guard.fail(Feature.INDOOR_LOD, t);
            return false;
        }
    }

    void begin() {
        active = true;
        seen = hidden = consumed = false;
    }

    void accept(boolean mainViewSealed) {
        hidden = active && !seen && mainViewSealed;
        seen = true;
    }

    boolean take() {
        boolean result = active && hidden && !consumed;
        consumed = true;
        return result;
    }

    void end() {
        active = false;
    }
}
