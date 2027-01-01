package ee.vance.antimatter.gui;

import ee.vance.antimatter.core.Config;
import ee.vance.antimatter.loop.FpsCap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.GameSettings;
import org.lwjgl.opengl.Display;

/** Only display options belong to a preset. The last custom view can be restored after a restart. */
final class Presets {
    static final int FAST = 0, DEFAULT = 1, QUALITY = 2, CUSTOM = 3;
    static final String[] LABELS = {"Performance", "Default", "Best Graphics", "Custom"};
    // Three large buttons and a smaller one, within the 310 pixel row even at the smallest GUI size.
    static int left(int i) { return i * 88; }
    static int width(int i) { return i == CUSTOM ? 46 : 86; }

    private final Minecraft mc;
    private final String key;
    private int selected;
    private View custom;

    Presets(Minecraft mc, String version) {
        this.mc = mc;
        key = "video." + version + ".";
        String name = Config.text(key + "preset", "");
        // "fast" was High FPS. An old profile or a modpack may already have its own options.
        selected = name.equals("fast") ? FAST : name.equals("quality") ? QUALITY
                : name.isEmpty() || name.equals("default") ? DEFAULT : CUSTOM;
        custom = View.read(Config.text(key + "custom", ""), mc.gameSettings);
        changed();
    }

    int selected() { return selected; }

    private View view(int preset) {
        if (preset == FAST) return new View(8, false, 1, 1, 1, false, 260, false);
        if (preset == DEFAULT) return new View(mc.isJava64bit() ? 12 : 8, true, 2, 2, 0, true, 120, true);
        if (preset == QUALITY) return new View(12, true, 2, 2, 0, true, custom.limit, custom.vsync);
        return custom;
    }

    /** A manual change takes precedence, including an edit to options.txt outside the game. */
    void changed() {
        if (selected != CUSTOM && !view(selected).matches(mc.gameSettings)) selected = CUSTOM;
    }

    void choose(int preset) {
        changed();
        if (selected == preset) return;
        if (selected == CUSTOM) {
            custom = new View(mc.gameSettings);
            Config.set(key + "custom", custom.save());
        }
        view(preset).apply(mc);
        selected = preset;
    }

    void save() {
        changed();
        Config.set(key + "preset", selected == FAST ? "fast" : selected == QUALITY ? "quality"
                : selected == DEFAULT ? "default" : "custom");
    }

    private static final class View {
        final int distance, ao, clouds, particles, limit;
        final boolean fancy, shadows, vsync;

        View(GameSettings o) {
            this(o.renderDistanceChunks, o.fancyGraphics, o.ambientOcclusion, Quality.clouds(o), o.particleSetting,
                    Quality.shadows(o), o.limitFramerate, o.enableVsync);
        }

        View(int distance, boolean fancy, int ao, int clouds, int particles, boolean shadows, int limit, boolean vsync) {
            this.distance = distance;
            this.fancy = fancy;
            this.ao = ao;
            this.clouds = clouds;
            this.particles = particles;
            this.shadows = shadows;
            this.limit = limit;
            this.vsync = vsync;
        }

        String save() {
            return distance + "," + fancy + "," + ao + "," + clouds + "," + particles + "," + shadows + "," + limit + "," + vsync;
        }

        static View read(String value, GameSettings o) {
            String[] v = value.split(",");
            if (v.length == 8) try {
                View view = new View(Integer.parseInt(v[0]), Boolean.parseBoolean(v[1]), Integer.parseInt(v[2]),
                        Integer.parseInt(v[3]), Integer.parseInt(v[4]), Boolean.parseBoolean(v[5]), Integer.parseInt(v[6]),
                        Boolean.parseBoolean(v[7]));
                if (view.distance >= 2 && view.distance <= Quality.MAX_DISTANCE && view.ao >= 0 && view.ao <= 2
                        && view.clouds >= 0 && view.clouds <= 2 && view.particles >= 0 && view.particles <= 2
                        && view.limit >= FpsCap.LEAST && view.limit <= FpsCap.MOST && view.save().equals(value)) return view;
            } catch (NumberFormatException ignored) { }
            return new View(o);
        }

        boolean matches(GameSettings o) {
            return distance == o.renderDistanceChunks && fancy == o.fancyGraphics && ao == o.ambientOcclusion
                    && clouds == Quality.clouds(o) && particles == o.particleSetting && shadows == Quality.shadows(o)
                    && limit == o.limitFramerate && vsync == o.enableVsync;
        }

        void apply(Minecraft mc) {
            GameSettings o = mc.gameSettings;
            boolean rebuild = o.fancyGraphics != fancy || o.ambientOcclusion != ao || o.renderDistanceChunks != distance;
            o.renderDistanceChunks = distance;
            o.fancyGraphics = fancy;
            o.ambientOcclusion = ao;
            Quality.apply(o, clouds, shadows);
            o.particleSetting = particles;
            o.limitFramerate = limit;
            if (o.enableVsync != vsync) {
                o.enableVsync = vsync;
                Display.setVSyncEnabled(vsync);
            }
            if (rebuild && Quality.inWorld(mc)) mc.renderGlobal.loadRenderers();
        }
    }
}
