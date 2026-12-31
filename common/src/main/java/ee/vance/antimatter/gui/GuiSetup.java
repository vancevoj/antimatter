package ee.vance.antimatter.gui;

import com.mojang.blaze3d.shaders.Uniform;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;

/** Mod bus wiring for the icon atlas: its shader and the resource reload signal. */
public final class GuiSetup {
    static ShaderInstance iconShader;
    static Uniform depthOrigin;

    private GuiSetup() {
    }

    public static void init(IEventBus modBus) {
        if (!Feature.GUI_ATLAS.on()) {
            return;
        }
        modBus.addListener(RegisterShadersEvent.class, e -> {
            try {
                e.registerShader(new ShaderInstance(e.getResourceProvider(),
                        ResourceLocation.fromNamespaceAndPath("antimatter", "gui_icon"), DefaultVertexFormat.POSITION_TEX), s -> {
                    iconShader = s;
                    depthOrigin = s.getUniform("DepthOrigin");
                });
            } catch (Throwable t) {
                Guard.fail(Feature.GUI_ATLAS, t);
            }
        });
        modBus.addListener(RegisterClientReloadListenersEvent.class,
                e -> e.registerReloadListener((ResourceManagerReloadListener) rm -> IconAtlas.onReload()));
    }
}
