package ee.vance.antimatter.client;

import net.neoforged.fml.ModList;

/** "Antimatter 1.2.3" for the corner of a menu, from what is really installed, so it never has to be written anywhere. */
public final class VersionLine {
    /** Small: this part of the size of other text. */
    public static final float SIZE = .75f;
    public static final int COLOR = 0xFF808080;
    private static String own;

    private VersionLine() {
    }

    public static String own() {
        if (own == null) own = of("antimatter", "Antimatter");
        return own;
    }

    /** {@code id}: the mod, {@code name}: as it is shown. Only the name when the loader knows no version. */
    public static String of(String id, String name) {
        String v = ModList.get().getModContainerById(id).map(c -> c.getModInfo().getVersion().toString()).orElse("");
        return (name + " " + plain(v)).trim();
    }

    /** Without the version of Minecraft, which some files have in front of it or behind it. */
    static String plain(String version) {
        return version.replaceFirst("^(?:1\\.\\d+(?:\\.\\d+)?|2\\d\\.\\d+(?:\\.\\d+)?)-(?=\\d)", "").replaceFirst("\\+.*$", "");
    }
}
