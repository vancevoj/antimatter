package ee.vance.antimatter.early;

import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The game's own core shaders read from its files, with {@code #moj_import <x.glsl>} lines replaced by the include. */
final class GameShaders {
    private static final Pattern IMPORT = Pattern.compile("^\\s*#moj_import\\s*<([^>]+)>\\s*$", Pattern.MULTILINE);

    private GameShaders() {
    }

    /** {vertex, fragment} sources of {@code assets/minecraft/shaders/core/<name>}, or null when missing. */
    static String[] core(VanillaTitle v, String name) {
        String vsh = text(v, "assets/minecraft/shaders/core/" + name + ".vsh");
        String fsh = text(v, "assets/minecraft/shaders/core/" + name + ".fsh");
        if (vsh == null || fsh == null) {
            return null;
        }
        return new String[]{resolve(v, vsh), resolve(v, fsh)};
    }

    private static String resolve(VanillaTitle v, String src) {
        Matcher m = IMPORT.matcher(src);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String inc = text(v, "assets/minecraft/shaders/include/" + m.group(1));
            if (inc == null) {
                throw new IllegalStateException("shader include missing: " + m.group(1));
            }
            m.appendReplacement(out, Matcher.quoteReplacement(inc.replaceAll("(?m)^\\s*#\\s*version.*$", "")));
        }
        m.appendTail(out);
        return out.toString();
    }

    private static String text(VanillaTitle v, String path) {
        byte[] b = v.raw(path);
        return b == null ? null : new String(b, StandardCharsets.UTF_8);
    }
}
