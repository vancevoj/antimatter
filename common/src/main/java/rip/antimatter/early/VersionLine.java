package rip.antimatter.early;

/** Read versions from the installed client and add-on, including in the standalone edition. */
public final class VersionLine {
    public static final String OWN = installed("Antimatter", "/antimatter-install.properties");
    public static final String ADDON = installed("Antimatter Shaders", "/antimatter-addons/antimatter_shaders.properties");
    public static final int COLOR = 0xff808080;

    private VersionLine() {}

    private static String installed(String name, String file) {
        java.util.Properties p = new java.util.Properties();
        try {
            java.io.InputStream in = VersionLine.class.getResourceAsStream(file);
            if (in == null) return name;
            try { p.load(in); } finally { in.close(); }
        } catch (java.io.IOException unreadable) { return name; }
        return (name + " " + p.getProperty("version", "")).trim();
    }

    static void draw(NavGui g, int width, int height, boolean addon) {
        String label = addon ? ADDON : OWN;
        float scale = Math.min(.75f, (width / 2f - 80) / Math.max(1, g.width(label)));
        if (scale > .4f) g.text(label, 4, height - 4 - 8 * scale, scale, COLOR);
    }
}
