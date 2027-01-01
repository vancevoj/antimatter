package ee.vance.antimatter.blur;

import ee.vance.antimatter.core.Config;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.frame.FrameTimeline;
import ee.vance.antimatter.gpu.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Three separable box filters. Each linear tap covers two adjacent texels. */
public final class MenuBlur {
    private static Pipeline filter;
    private static net.minecraft.client.renderer.PanoramaRenderer scene;
    private static GpuBuffer x, y;
    private static GpuTexture temp;
    private static RenderTarget intermediate;
    private static int width, height, radius;
    private static long last = Long.MIN_VALUE;
    private static boolean failed;

    private MenuBlur() {}

    /** Older clients draw dirt behind Settings. Use this game's own title scene in themed menus. */
    public static void title(Screen screen, GuiGraphics graphics) {
        Minecraft mc = Minecraft.getInstance();
        if (scene == null) scene = new net.minecraft.client.renderer.PanoramaRenderer(net.minecraft.client.gui.screens.TitleScreen.CUBE_MAP);
        graphics.flush();
        scene.render(mc.getDeltaFrameTime(), 1);
        behind(screen, graphics);
        graphics.fill(0, 0, screen.width, screen.height, 0xA0000000);
        graphics.flush();
    }

    public static void behind(Screen screen, GuiGraphics graphics) {
        boolean container = screen instanceof AbstractContainerScreen<?>;
        int amount = container ? Config.inventoryBlur : Config.menuBlur;
        if (amount == 0 || failed) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != screen) return;
        long frame = FrameTimeline.frameIndex();
        if (frame != 0 && frame == last) return;
        last = frame;
        try {
            graphics.flush();
            if (container) draw(amount);
            else BlurCache.process(amount, () -> draw(amount));
        } catch (Throwable t) {
            failed = true;
            Log.error("Menu blur disabled for this session.", t);
        }
    }

    private static void draw(int amount) {
        var main = Minecraft.getInstance().getMainRenderTarget();
        int id = main.getColorTextureId();
        int w = main.width, h = main.height;
        if (id <= 0 || w < 1 || h < 1) return;
        GpuDevice device = Gpu.device();
        var guest = device.guest();
        if (guest == null) return;
        if (filter == null) {
            filter = device.createPipeline(PipelineDesc.of("menu blur", "blur_cache_copy", "menu_blur")
                    .sampler("Source").uniformBuffer("Blur"));
        }
        if (width != w || height != h || intermediate == null) {
            free();
            width = w;
            height = h;
            temp = device.createTexture("menu blur", GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_RENDER_ATTACHMENT,
                    GpuFormat.RGBA8, w, h);
            intermediate = device.createTarget("menu blur pass", temp, null);
        }
        if (radius != amount) {
            if (x != null) x.close();
            if (y != null) y.close();
            x = axis(device, 1f / w, 0, amount);
            y = axis(device, 0, 1f / h, amount);
            radius = amount;
        }
        GpuTexture source = guest.borrowTexture2D(id, GpuFormat.RGBA8, w, h);
        RenderTarget target = device.vanillaTarget(main);
        CommandEncoder encoder = device.encoder();
        for (int i = 0; i < 3; i++) {
            pass(encoder, source, intermediate, x);
            pass(encoder, temp, target, y);
        }
    }

    private static GpuBuffer axis(GpuDevice d, float dx, float dy, float r) {
        ByteBuffer data = ByteBuffer.allocateDirect(16).order(ByteOrder.nativeOrder());
        data.putFloat(dx).putFloat(dy).putFloat(r).putFloat(0).flip();
        return d.createBuffer("blur direction", GpuBuffer.USAGE_UNIFORM, data);
    }

    private static void pass(CommandEncoder e, GpuTexture from, RenderTarget to, GpuBuffer axis) {
        RenderPass p = e.beginPass(to);
        try {
            p.setPipeline(filter);
            p.setTexture(0, from, RenderPass.Sampler.LINEAR_CLAMP);
            p.setUniformBuffer(1, axis, 0, 16);
            p.draw(0, 3);
        } finally {
            p.end();
        }
    }

    private static void free() {
        if (intermediate != null) intermediate.close();
        if (temp != null) temp.close();
        if (x != null) x.close();
        if (y != null) y.close();
        x = y = null;
        radius = 0;
        intermediate = null;
        temp = null;
    }

    public static void close() {
        free();
        BlurCache.close();
        if (filter != null) filter.close();
        filter = null;
        scene = null;
        last = Long.MIN_VALUE;
    }
}
