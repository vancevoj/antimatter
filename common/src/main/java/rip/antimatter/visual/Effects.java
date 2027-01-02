package rip.antimatter.visual;

import rip.antimatter.core.Config;

/** Snapshot sliders once per edit. Drawing items and building land never parse properties. */
public final class Effects {
    private static volatile long revision = -1;
    private static float fov, distortion, glint, speed, range;
    private static int radius, dim, blur, menu;

    private Effects() {}
    public static float value(String key, float initial, float min, float max) {
        try {
            float f = Float.parseFloat(Config.text(key, Float.toString(initial)));
            return Float.isFinite(f) ? Math.min(max, Math.max(min, f)) : initial;
        } catch (NumberFormatException bad) { return initial; }
    }

    private static void refresh() {
        long now = Config.revision();
        if (now == revision) return;
        fov = value("fovEffectScale", 1, 0, 1);
        distortion = value("screenEffectScale", 1, 0, 1);
        glint = value("glintStrength", .75f, 0, 1) / .75f;
        speed = value("glintSpeed", .5f, 0, 1) * 2;
        range = value("entityDistanceScaling", 1, .5f, 5);
        radius = (int) value("biomeBlendRadius", 2, 0, 7);
        dim = (int) value("inventory.dimming", 50, 0, 100);
        blur = (int) value("inventory.blur", 0, 0, 10);
        menu = (int) value("menuBackgroundBlurriness", 5, 0, 10);
        revision = now;
    }

    public static float fov(float amount) { refresh(); return fov == 1 ? amount : 1 + (amount - 1) * fov; }
    public static float portal(float amount) { refresh(); return amount * distortion; }
    public static float strength() { refresh(); return glint; }
    public static float speed() { refresh(); return speed; }
    public static double distance(double amount) { refresh(); return amount * range; }
    public static int radius() { refresh(); return radius; }
    public static int blur(boolean inventory) { refresh(); return inventory ? blur : menu; }
    public static int dimming() { refresh(); return dim; }

    public static int tint(int color) {
        float k = strength();
        if (k == 1) return color;
        int r = Math.min(255, Math.round((color >> 16 & 255) * k));
        int g = Math.min(255, Math.round((color >> 8 & 255) * k));
        int b = Math.min(255, Math.round((color & 255) * k));
        return (color & 0xff000000) | r << 16 | g << 8 | b;
    }
}
