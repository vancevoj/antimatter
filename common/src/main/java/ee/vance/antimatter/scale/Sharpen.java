package ee.vance.antimatter.scale;

import ee.vance.antimatter.core.Config;

import java.util.Locale;

/**
 * Upscale sharpening ({@code render.upscaleSharpening}): how strongly {@link Upscale} sharpens while it brings the world to
 * the window's size. Only below 100 percent. In this order: safe mode (off), the player's choice, Auto (half strength).
 * The same rules as on every other version.
 */
public final class Sharpen {
    /** Auto's strength (0..1). */
    public static final float AUTO = 0.5f;

    private Sharpen() {
    }

    /** The strength now (0: off, else up to 1). */
    public static float strength() {
        return resolve(Config.safeMode(), Config.sharpenMode);
    }

    static float resolve(boolean safe, String mode) {
        return safe ? 0f : modeStrength(mode);
    }

    /** A Video Settings mode as a strength: auto is {@link #AUTO}, off 0, a percent its fraction. */
    static float modeStrength(String mode) {
        if (mode == null || "auto".equals(mode)) return AUTO;
        if ("off".equals(mode)) return 0f;
        try {
            return Math.clamp(Integer.parseInt(mode) / 100f, 0f, 1f);
        } catch (NumberFormatException bad) {
            return AUTO;
        }
    }

    /** The weight of a neighbour at full amount: -1/8 at strength 0 (the mildest), -1/5 at 1 (the strongest that stays stable). */
    static float lobe(float strength) {
        return -1f / (8f - 3f * Math.clamp(strength, 0f, 1f));
    }

    /** For /antimatter scale. */
    public static String line() {
        String from = Config.safeMode() ? "safe mode" : "auto".equals(Config.sharpenMode) ? "auto" : "set";
        float s = strength();
        return String.format(Locale.ROOT, "Upscale sharpening: %s, %s%s", from, s <= 0f ? "off" : Math.round(s * 100f) + "% strength", Upscale.line());
    }
}
