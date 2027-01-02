package rip.antimatter.early;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.lwjgl.stb.STBImage;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;

/** The game's texts and pictures for the early menus, read through the files of the first window (start/StartFiles). */
final class VanillaTitle {
    record Img(int w, int h, byte[] rgba) {
    }

    /** "minecraft/textures/...": the file the game would use, or null. */
    private final Function<String, byte[]> files;
    private volatile Map<String, String> words = Map.of();
    private final Map<String, Img> images = new HashMap<>();
    private final Map<String, JsonObject> metas = new HashMap<>();

    /** The same path in everything that has it, the lowest first. */
    private final Function<String, List<byte[]>> all;

    VanillaTitle(Function<String, byte[]> files, Function<String, List<byte[]>> all) {
        this.files = files;
        this.all = all;
        setLanguage("en_us");
    }

    String vsh() {
        return new String(raw("assets/minecraft/shaders/core/position_tex_color.vsh"), StandardCharsets.UTF_8);
    }

    String fsh() {
        return new String(raw("assets/minecraft/shaders/core/position_tex_color.fsh"), StandardCharsets.UTF_8);
    }

    byte[] raw(String path) {
        return files.apply(path.substring("assets/".length()));
    }

    /** For {@link EarlyClick}: name and content of each layer that has the file. */
    List<Object[]> layers(String path) {
        List<Object[]> out = new ArrayList<>();
        for (byte[] b : all.apply(path.substring("assets/".length()))) out.add(new Object[]{"layer " + out.size(), b});
        return out;
    }

    String layerOf(String path) {
        return "the top one";
    }

    private JsonObject json(String path) {
        byte[] b = files.apply(path);
        try {
            return b == null ? null : JsonParser.parseString(new String(b, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (RuntimeException broken) {
            return null;
        }
    }

    // ---- texts

    void setLanguage(String code) {
        Say.language(code);
        Map<String, String> next = new HashMap<>();
        for (String c : code.equals("en_us") ? new String[]{"en_us"} : new String[]{"en_us", code}) {
            JsonObject o = json("minecraft/lang/" + c + ".json");
            if (o != null) o.entrySet().forEach(e -> next.put(e.getKey(), e.getValue().getAsString()));
        }
        if (!next.isEmpty()) {
            // The early screens ask for the newer names. This version of Minecraft shows other texts there.
            next.put("options.accessibility", next.getOrDefault("options.accessibility.title", "Accessibility Settings..."));
            next.put("options.chat", next.getOrDefault("options.chat.title", "Chat Settings..."));
            next.put("options.language.title", next.getOrDefault("options.language", "Language..."));
            next.put("options.languageAccuracyWarning", "(" + next.getOrDefault("options.languageWarning", "Language translations may not be 100% accurate").replace("%%", "%") + ")");
            next.put("options.font", next.getOrDefault("options.forceUnicodeFont", "Force Unicode Font"));
            next.put("selectWorld.commands", next.getOrDefault("selectWorld.cheats", "Cheats"));
            next.putIfAbsent("options.accessibility.menu_background_blurriness", "Menu Background Blur");
            NavUi.switches(next.getOrDefault("options.on", "ON"), next.getOrDefault("options.off", "OFF"));
            words = next;
            langVersion++;
        }
    }

    boolean has(String key) {
        return words.containsKey(key);
    }

    String tr(String key) {
        return words.getOrDefault(key, key);
    }

    String tr(String key, String fallback) {
        return words.getOrDefault(key, fallback);
    }

    /** A text with its %s and %1$s filled in; %% is a percent sign. */
    String fmt(String key, Object... args) {
        String f = tr(key);
        StringBuilder out = new StringBuilder();
        for (int i = 0, next = 0; i < f.length(); i++) {
            char c = f.charAt(i), d = c == '%' && i + 1 < f.length() ? f.charAt(i + 1) : 0;
            if (d == '%') {
                out.append('%');
                i++;
            } else if (d == 's' || d == 'd') {
                out.append(next < args.length ? args[next] : "");
                next++;
                i++;
            } else if (d >= '1' && d <= '9' && f.startsWith("$s", i + 2)) {
                out.append(d - '1' < args.length ? args[d - '1'] : "");
                i += 3;
            } else out.append(c);
        }
        return out.toString();
    }

    /** Every language the game has: code, "Name (Region)", by code. */
    Map<String, String> languages() {
        Map<String, String> out = new TreeMap<>();
        JsonObject all = json("pack.mcmeta");
        if (all != null && all.has("language")) for (var e : all.getAsJsonObject("language").entrySet()) {
            JsonObject o = e.getValue().getAsJsonObject();
            out.put(e.getKey(), o.get("name").getAsString() + " (" + o.get("region").getAsString() + ")");
        }
        if (out.isEmpty()) out.put("en_us", "English (US)");
        return out;
    }

    private volatile int langVersion;
    private volatile boolean changed;
    private NavFont font;
    String splash = "";
    int mods() { return rip.antimatter.platform.Mods.ids().size(); }
    String mcVersion() { return "1.20.1"; }
    String todaySplash() { return splash; }
    int langVersion() { return langVersion; }
    void relayout() { changed = true; }
    boolean layoutChanged() { boolean redraw = changed; changed = false; return redraw; }
    private NavFont font() { return font == null ? (font = NavFont.load(this)) : font; }
    int width(String text) { return font().width(text); }
    int advance(char c) { return Math.round(font().advance(c)); }

    private Img legacySprite(String key) {
        String prefix = "textures/gui/sprites/";
        if (!key.startsWith(prefix)) return null;
        return switch (key.substring(prefix.length())) {
            case "widget/button.png" -> crop("widgets", 256, 256, 66, 200);
            case "widget/button_highlighted.png" -> crop("widgets", 256, 256, 86, 200);
            case "icon/language.png" -> crop("widgets", 256, 256, 106, 20);
            case "icon/accessibility.png" -> crop("accessibility", 32, 64, 0, 20);
            default -> null;
        };
    }

    private Img crop(String sheet, int width, int height, int y, int columns) {
        Img img = image("textures/gui/" + sheet + ".png");
        if (img == null) return null;
        int xSize = columns * img.w / width;
        int ySize = 20 * img.h / height;
        int at = y * img.h / height;
        if (xSize == 0 || ySize == 0 || at + ySize > img.h) return null;
        byte[] out = new byte[4 * xSize * ySize];
        for (int row = 0; row < ySize; row++) {
            System.arraycopy(img.rgba, (at + row) * img.w * 4, out, row * xSize * 4, xSize * 4);
        }
        return new Img(xSize, ySize, out);
    }

    // ---- pictures

    /** "textures/...": null when missing or not readable. */
    synchronized Img image(String key) {
        if (!images.containsKey(key)) {
            byte[] b = files.apply("minecraft/" + key);
            images.put(key, b == null ? legacySprite(key) : decodeImage(b));
        }
        return images.get(key);
    }

    /** What the picture's .mcmeta says, or null. */
    synchronized JsonObject meta(String key) {
        if (!metas.containsKey(key)) metas.put(key, json("minecraft/" + key + ".mcmeta"));
        return metas.get(key);
    }

    static Img decodeImage(byte[] png) {
        ByteBuffer in = MemoryUtil.memAlloc(png.length);
        try (MemoryStack st = MemoryStack.stackPush()) {
            in.put(png).flip();
            IntBuffer w = st.mallocInt(1), h = st.mallocInt(1), c = st.mallocInt(1);
            ByteBuffer px = STBImage.stbi_load_from_memory(in, w, h, c, 4);
            if (px == null) return null;
            byte[] rgba = new byte[w.get(0) * h.get(0) * 4];
            px.get(0, rgba);   // without moving on: the picture is given back by its first byte
            STBImage.stbi_image_free(px);
            return new Img(w.get(0), h.get(0), rgba);
        } finally {
            MemoryUtil.memFree(in);
        }
    }
}
