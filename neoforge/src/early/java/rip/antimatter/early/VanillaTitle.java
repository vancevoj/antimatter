package rip.antimatter.early;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.joml.Matrix4f;
import org.lwjgl.stb.STBImage;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.lwjgl.opengl.GL32C.*;

/**
 * First launch of a pack (no recording yet): a vanilla-style title screen built from the game's own assets (the client
 * resources jar and the launcher's asset index): the panorama, logo, buttons with vanilla's widget sprites, the bitmap
 * font, the splash line, version and copyright lines, laid out like {@code TitleScreen.init} with NeoForge's Mods
 * button. It is a {@link Scene} like a recording, so the replay, hover, queued clicks and the bar all work the same.
 * It is an approximation: a pack that changes the title screen (FancyMenu layouts, resource packs, extra buttons) looks
 * different, so the hand-over does not wait for an identical frame; later launches use the proven recording.
 */
public final class VanillaTitle {
    private final Map<String, Img> img = new HashMap<>();
    private final int[] advance = new int[256];
    private final Map<String, String> lang = new HashMap<>();
    private final List<String> splashes = new ArrayList<>();
    private String vsh, fsh;
    private int modCount;
    private String mcVersion = "", nfVersion = "";

    record Img(int w, int h, byte[] rgba) {
    }

    private VanillaTitle() {
    }

    // ---------------------------------------------------------------- assets

    /** Reads everything from the game's files (in the preload thread); null when something is missing. */
    static VanillaTitle load(Map<String, String> args, Map<String, String> options) {
        try {
            VanillaTitle t = new VanillaTitle();
            t.mcVersion = args.getOrDefault("fml.mcVersion", "");
            t.nfVersion = args.getOrDefault("fml.neoForgeVersion", "");
            Res r = Res.open(args, options);
            if (r == null) {
                return null;
            }
            t.res = r; // kept open: the early menus read more of the game's files on demand (closed at hand-over)
            {
                t.vsh = r.text("assets/minecraft/shaders/core/position_tex_color.vsh");
                t.fsh = r.text("assets/minecraft/shaders/core/position_tex_color.fsh");
                for (String k : new String[]{"textures/gui/title/minecraft.png", "textures/gui/title/edition.png",
                        "textures/gui/sprites/widget/button.png", "textures/gui/sprites/widget/button_highlighted.png",
                        "textures/gui/sprites/icon/language.png", "textures/gui/sprites/icon/accessibility.png",
                        "textures/font/ascii.png"}) {
                    t.img.put(k, decode(r.bytes("assets/minecraft/" + k)));
                }
                for (int i = 0; i < 6; i++) {
                    String k = "textures/gui/title/background/panorama_" + i + ".png";
                    t.img.put(k, decode(r.bytes("assets/minecraft/" + k)));
                }
                String ov = "textures/gui/title/background/panorama_overlay.png";
                t.img.put(ov, decode(r.bytes("assets/minecraft/" + ov)));
                JsonObject en = JsonParser.parseString(r.text("assets/minecraft/lang/en_us.json")).getAsJsonObject();
                en.entrySet().forEach(e -> t.lang.put(e.getKey(), e.getValue().getAsString()));
                String code = options.getOrDefault("lang", "en_us");
                if (!code.equals("en_us")) {
                    byte[] l = r.bytesOrNull("assets/minecraft/lang/" + code + ".json");
                    if (l != null) {
                        JsonParser.parseString(new String(l, StandardCharsets.UTF_8)).getAsJsonObject().entrySet()
                                .forEach(e -> t.lang.put(e.getKey(), e.getValue().getAsString()));
                    }
                }
                for (String line : r.text("assets/minecraft/texts/splashes.txt").split("\n")) {
                    if (!line.isBlank() && line.hashCode() != 125780783) {
                        t.splashes.add(line.trim());
                    }
                }
            }
            t.metrics();
            // Until FML's list is there: the count the real title showed last launch for these same mods, else the jars.
            int last = Instant.lastModCount();
            t.modCount = last > 0 ? last : countMods() + 2;
            return t;
        } catch (Throwable e) {
            Instant.log("vanilla-style first screen not available: " + e);
            return null;
        }
    }

    /** Cheap check (file existence only) that the game's own title assets can be read. */
    static boolean findable(Map<String, String> args) {
        try {
            boolean jar = ClassLoader.getSystemResource("assets/minecraft/textures/font/ascii.png") != null;
            if (!jar) {
                String lib = System.getProperty("libraryDirectory");
                String nf = args.getOrDefault("fml.neoFormVersion", ""), mc = args.getOrDefault("fml.mcVersion", "");
                jar = lib != null && Files.isRegularFile(Path.of(lib, "net", "minecraft", "client", mc + "-" + nf, "client-" + mc + "-" + nf + "-extra.jar"));
            }
            String dir = args.get("assetsDir"), idx = args.get("assetIndex");
            return jar && dir != null && idx != null && Files.isRegularFile(Path.of(dir, "indexes", idx + ".json"));
        } catch (Throwable t) {
            return false;
        }
    }

    private static int countMods() {
        int n = 0;
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(net.neoforged.fml.loading.FMLPaths.MODSDIR.get(), "*.jar")) {
            for (Path ignored : ds) {
                n++;
            }
        } catch (IOException | RuntimeException ignored) {
            // no mods folder
        }
        return n;
    }

    /** The client resources jar (development class path or the launcher's library folder) and the asset index. */
    private static final class Res implements AutoCloseable {
        ZipFile jar;
        Path objects;
        Map<String, String> index = new HashMap<>();

        /** Resource packs turned on (options.txt, plus packs a pack forces on with Resource Pack Overrides), top first. */
        final List<Object> packs = new ArrayList<>();

        static Res open(Map<String, String> args, Map<String, String> options) throws IOException {
            Res r = new Res();
            r.openPacks(options);
            URL u = ClassLoader.getSystemResource("assets/minecraft/textures/font/ascii.png");
            if (u != null && u.getProtocol().equals("jar")) {
                String f = u.getPath();
                f = f.substring(f.indexOf(':') + 1, f.indexOf("!/"));
                r.jar = new ZipFile(java.net.URLDecoder.decode(f, StandardCharsets.UTF_8));
            } else {
                String lib = System.getProperty("libraryDirectory");
                String nf = args.getOrDefault("fml.neoFormVersion", ""), mc = args.getOrDefault("fml.mcVersion", "");
                if (lib != null && !nf.isEmpty()) {
                    Path p = Path.of(lib, "net", "minecraft", "client", mc + "-" + nf, "client-" + mc + "-" + nf + "-extra.jar");
                    if (Files.isRegularFile(p)) {
                        r.jar = new ZipFile(p.toFile());
                    }
                }
            }
            String dir = args.get("assetsDir"), idx = args.get("assetIndex");
            if (r.jar == null || dir == null || idx == null) {
                r.close();
                return null;
            }
            Path ip = Path.of(dir, "indexes", idx + ".json");
            if (Files.isRegularFile(ip)) {
                JsonObject o = JsonParser.parseString(Files.readString(ip)).getAsJsonObject().getAsJsonObject("objects");
                o.entrySet().forEach(e -> r.index.put(e.getKey(), e.getValue().getAsJsonObject().get("hash").getAsString()));
            }
            r.objects = Path.of(dir, "objects");
            return r;
        }

        private void openPacks(Map<String, String> options) {
            try {
                Path game = net.neoforged.fml.loading.FMLPaths.GAMEDIR.get();
                for (String name : ResourcePacks.order(game, options.get("resourcePacks"))) {
                    Path p = game.resolve("resourcepacks").resolve(name);
                    try {
                        if (Files.isDirectory(p)) {
                            packs.add(p);
                        } else if (Files.isRegularFile(p)) {
                            packs.add(new ZipFile(p.toFile()));
                        }
                    } catch (IOException | RuntimeException e) {
                        Instant.log("resource pack not readable for the early screen: " + name + " (" + e + ")");
                    }
                }
            } catch (Throwable t) {
                Instant.log("resource packs not read for the early screen: " + t);
            }
        }

        /** Resource packs (top first), then the asset index (the launcher's real panorama and languages), then the jar. */
        byte[] bytesOrNull(String path) throws IOException {
            for (Object pk : packs) {
                byte[] b = packBytes(pk, path);
                if (b != null) {
                    return b;
                }
            }
            return gameBytes(path);
        }

        static byte[] packBytes(Object pk, String path) throws IOException {
            if (pk instanceof Path dirPack) {
                Path f = dirPack.resolve(path);
                if (Files.isRegularFile(f)) {
                    return Files.readAllBytes(f);
                }
            } else if (pk instanceof ZipFile z) {
                ZipEntry ze = z.getEntry(path);
                if (ze != null) {
                    try (InputStream in = z.getInputStream(ze)) {
                        return in.readAllBytes();
                    }
                }
            }
            return null;
        }

        static String packName(Object pk) {
            return pk instanceof Path p ? p.getFileName().toString() : pk instanceof ZipFile z ? Path.of(z.getName()).getFileName().toString() : "?";
        }

        /** The game's own file: the asset index first, then the client resources jar. */
        byte[] gameBytes(String path) throws IOException {
            String key = path.startsWith("assets/") ? path.substring("assets/".length()) : path;
            String h = index.get(key);
            if (h != null) {
                Path p = objects.resolve(h.substring(0, 2)).resolve(h);
                if (Files.isRegularFile(p)) {
                    return Files.readAllBytes(p);
                }
            }
            ZipEntry e = jar.getEntry(path);
            if (e == null) {
                return null;
            }
            try (InputStream in = jar.getInputStream(e)) {
                return in.readAllBytes();
            }
        }

        byte[] bytes(String path) throws IOException {
            byte[] b = bytesOrNull(path);
            if (b == null) {
                throw new IOException("missing " + path);
            }
            return b;
        }

        String text(String path) throws IOException {
            return new String(bytes(path), StandardCharsets.UTF_8);
        }

        @Override
        public void close() throws IOException {
            if (jar != null) {
                jar.close();
            }
            for (Object pk : packs) {
                if (pk instanceof ZipFile z) {
                    z.close();
                }
            }
        }
    }

    private static Img decode(byte[] png) {
        ByteBuffer in = MemoryUtil.memAlloc(png.length);
        try (MemoryStack st = MemoryStack.stackPush()) {
            in.put(png).flip();
            IntBuffer w = st.mallocInt(1), h = st.mallocInt(1), c = st.mallocInt(1);
            ByteBuffer px = STBImage.stbi_load_from_memory(in, w, h, c, 4);
            if (px == null) {
                throw new IllegalStateException("image decode: " + STBImage.stbi_failure_reason());
            }
            byte[] out = new byte[w.get(0) * h.get(0) * 4];
            // Absolute read: stbi_image_free takes the buffer's current position as the address, so a relative get
            // here freed the end of the image instead of its start (heap corruption; the jemalloc crashes at loader
            // thread exit and "Corrupt PNG" on later decodes).
            px.get(0, out);
            STBImage.stbi_image_free(px);
            return new Img(w.get(0), h.get(0), out);
        } finally {
            MemoryUtil.memFree(in);
        }
    }

    /** Bitmap font advances like vanilla's provider: rightmost non-empty column of the cell, plus one. */
    private void metrics() {
        Img a = img.get("textures/font/ascii.png");
        int cw = a.w / 16, ch = a.h / 16;
        for (int c = 0; c < 256; c++) {
            int cx = (c % 16) * cw, cy = (c / 16) * ch, right = -1;
            for (int x = cw - 1; x >= 0 && right < 0; x--) {
                for (int y = 0; y < ch; y++) {
                    if ((a.rgba[((cy + y) * a.w + cx + x) * 4 + 3] & 0xFF) != 0) {
                        right = x;
                        break;
                    }
                }
            }
            advance[c] = right + 2;
        }
        advance[' '] = 4;
    }

    /** Mods as the branding line counts them: FML's list once discovery is done, else the mods folder estimate. */
    int mods() {
        try {
            var list = net.neoforged.fml.loading.FMLLoader.getLoadingModList();
            if (list != null && !list.getMods().isEmpty()) {
                return list.getMods().size();
            }
        } catch (Throwable ignored) {
            // not there yet
        }
        return modCount;
    }

    /** True when the branding line would read differently now (FML finished discovery since the layout). */
    boolean modsChanged(Scene s) {
        return s.synthetic && (s.label != mods() || s.langVersion != langVersion);
    }

    int width(String s) {
        int w = 0;
        for (char ch : s.toCharArray()) {
            w += ch < 256 ? advance[ch] : 6;
        }
        return w;
    }

    String tr(String key, String fallback) {
        return lang.getOrDefault(key, fallback);
    }

    String tr(String key) {
        return lang.getOrDefault(key, key);
    }

    /** A translated string with its %s and %1$s arguments filled in, like the game's translatable components. */
    /** True when the loaded language (vanilla's and the resource packs') has this key. */
    boolean has(String key) {
        return lang.containsKey(key);
    }

    String fmt(String key, Object... args) {
        String f = lang.getOrDefault(key, key);
        StringBuilder out = new StringBuilder();
        int next = 0;
        for (int i = 0; i < f.length(); i++) {
            char c = f.charAt(i);
            if (c == '%' && i + 1 < f.length()) {
                char d = f.charAt(i + 1);
                if (d == '%') {
                    out.append('%');
                    i++;
                    continue;
                }
                if (d == 's') {
                    out.append(next < args.length ? args[next] : "");
                    next++;
                    i++;
                    continue;
                }
                int j = i + 1;
                while (j < f.length() && Character.isDigit(f.charAt(j))) {
                    j++;
                }
                if (j > i + 1 && j + 1 < f.length() && f.charAt(j) == '$' && f.charAt(j + 1) == 's') {
                    int n = Integer.parseInt(f.substring(i + 1, j)) - 1;
                    out.append(n >= 0 && n < args.length ? args[n] : "");
                    i = j + 1;
                    continue;
                }
            }
            out.append(c);
        }
        return out.toString();
    }

    String vsh() {
        return vsh;
    }

    // ---------------------------------------------------------------- for the FancyMenu title (FancyTitle)

    int advance(char c) {
        return c < 256 ? advance[c] : 6;
    }

    String mcVersion() {
        return mcVersion;
    }

    /** The line that is already to be seen, or null. */
    synchronized void keepSplash(String line) {
        if (line != null) {
            today = line;
        }
    }

    /** Today's splash line for this launch (kept across relayouts and screens). */
    synchronized String todaySplash() {
        if (today == null && !splashes.isEmpty()) {
            today = splashes.get(ThreadLocalRandom.current().nextInt(splashes.size()));
        }
        return today;
    }

    String fsh() {
        return fsh;
    }

    String nfVersion() {
        return nfVersion;
    }

    // ---------------------------------------------------------------- on-demand files (early menus)

    private Res res;
    private volatile int langVersion;
    private final Map<String, Img> lazy = new HashMap<>();
    private final Map<String, JsonObject> metas = new HashMap<>();

    /** An image of the game's assets ("textures/gui/..."), decoded on first use; null when the game has none. */
    synchronized Img image(String key) {
        Img i = img.get(key);
        if (i != null) {
            return i;
        }
        if (lazy.containsKey(key)) {
            return lazy.get(key);
        }
        try {
            byte[] b = res == null ? null : res.bytesOrNull("assets/minecraft/" + key);
            i = b == null ? null : decode(b);
        } catch (Throwable t) {
            i = null;
        }
        lazy.put(key, i);
        return i;
    }

    /** The JSON next to an asset ("textures/gui/sprites/widget/button.png" gives its .mcmeta), or null. */
    synchronized JsonObject meta(String key) {
        if (metas.containsKey(key)) {
            return metas.get(key);
        }
        JsonObject o = null;
        try {
            byte[] b = res == null ? null : res.bytesOrNull("assets/minecraft/" + key + ".mcmeta");
            o = b == null ? null : JsonParser.parseString(new String(b, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (Throwable ignored) {
            // no metadata
        }
        metas.put(key, o);
        return o;
    }

    /** A file of the game's assets by its path under assets/ (the asset index first), or null. */
    synchronized byte[] raw(String path) {
        try {
            return res == null ? null : res.bytesOrNull(path);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * A file from every layer that has it, bottom first (the game's own files, then the resource packs in their order,
     * the top one last), with each layer's name: how the game stacks a file such as sounds.json. Empty when none.
     */
    synchronized List<Object[]> layers(String path) {
        List<Object[]> out = new ArrayList<>();
        if (res == null) {
            return out;
        }
        try {
            byte[] game = res.gameBytes(path);
            if (game != null) {
                out.add(new Object[]{"the game", game});
            }
            for (int i = res.packs.size() - 1; i >= 0; i--) {
                byte[] b = res.packBytes(res.packs.get(i), path);
                if (b != null) {
                    out.add(new Object[]{Res.packName(res.packs.get(i)), b});
                }
            }
        } catch (Throwable ignored) {
            // what was read so far
        }
        return out;
    }

    /** The layer a file comes from (the top resource pack that has it, else the game), or null when none has it. */
    synchronized String layerOf(String path) {
        try {
            if (res == null) {
                return null;
            }
            for (Object pk : res.packs) {
                if (res.packBytes(pk, path) != null) {
                    return Res.packName(pk);
                }
            }
            return res.gameBytes(path) != null ? "the game" : null;
        } catch (Throwable t) {
            return null;
        }
    }

    static Img decodeImage(byte[] png) {
        return decode(png);
    }

    /** Every language the game ships, code to "Name (Region)", in the game's order (sorted by code). */
    synchronized java.util.TreeMap<String, String> languages() {
        java.util.TreeMap<String, String> out = new java.util.TreeMap<>();
        byte[] b = raw("assets/pack.mcmeta");
        if (b != null) {
            try {
                JsonObject l = JsonParser.parseString(new String(b, StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonObject("language");
                for (var e : l.entrySet()) {
                    JsonObject o = e.getValue().getAsJsonObject();
                    out.put(e.getKey(), o.get("name").getAsString() + " (" + o.get("region").getAsString() + ")");
                }
            } catch (Throwable ignored) {
                // none listed
            }
        }
        if (out.isEmpty()) {
            out.put("en_us", "English (US)");
        }
        return out;
    }

    /** Switches the early screens' text to another language (en_us underneath, like the game). */
    synchronized void setLanguage(String code) {
        Say.language(code);
        Map<String, String> next = new HashMap<>();
        try {
            for (String c : code.equals("en_us") ? new String[]{"en_us"} : new String[]{"en_us", code}) {
                byte[] b = raw("assets/minecraft/lang/" + c + ".json");
                if (b != null) {
                    JsonParser.parseString(new String(b, StandardCharsets.UTF_8)).getAsJsonObject().entrySet()
                            .forEach(e -> next.put(e.getKey(), e.getValue().getAsString()));
                }
            }
        } catch (Throwable ignored) {
            return;
        }
        if (!next.isEmpty()) {
            lang.clear();
            lang.putAll(next);
            NavUi.switches(next.getOrDefault("options.on", "ON"), next.getOrDefault("options.off", "OFF"));
            langVersion++;
        }
    }

    /** For other early screens built from these files: they are laid out again when this changes. */
    int langVersion() {
        return langVersion;
    }

    /** The next fitToWindow lays the vanilla-style title out again (an option it uses changed). */
    void relayout() {
        langVersion++;
    }

    // ---------------------------------------------------------------- the scene

    private Scene s;
    private final Map<String, Integer> texIndex = new HashMap<>();
    private String today;
    private Matrix4f guiProj, guiView;
    private int guiW, guiH;

    /** Lays the title screen out for this window and builds it as a scene (plain frame plus one per hovered button). */
    synchronized Scene build(int fbW, int fbH, int winW, int winH, Map<String, String> options) {
        s = new Scene();
        texIndex.clear(); // indices are per scene: a relayout builds a new scene with its own texture list
        s.synthetic = true;
        s.fbW = fbW;
        s.fbH = fbH;
        s.winW = winW;
        s.winH = winH;
        int opt = parseInt(options.get("guiScale"), 0);
        boolean unicode = "true".equals(options.get("forceUnicodeFont"));
        int scale = 1;
        while (scale != opt && scale < fbW && scale < fbH && fbW / (scale + 1) >= 320 && fbH / (scale + 1) >= 240) {
            scale++;
        }
        if (unicode && scale % 2 != 0) {
            scale++;
        }
        s.guiScale = scale;
        guiW = (int) Math.ceil((double) fbW / scale);
        guiH = (int) Math.ceil((double) fbH / scale);
        s.guiW = guiW;
        s.guiH = guiH;
        s.barRows = scale;
        s.panoramaSpeed = parseFloat(options.get("panoramaScrollSpeed"), 1f);
        s.screenClass = "net.minecraft.client.gui.screens.TitleScreen";
        s.label = mods();
        s.langVersion = langVersion;
        Scene.Program p = new Scene.Program();
        p.shaderTypes = new int[]{GL_VERTEX_SHADER, GL_FRAGMENT_SHADER};
        p.sources = new String[]{vsh, fsh};
        p.attribNames = new String[]{"Position", "UV0", "Color"};
        p.attribLocs = new int[]{0, 1, 2};
        s.programs.add(p);
        guiProj = new Matrix4f().setOrtho(0.0F, (float) ((double) fbW / scale), (float) ((double) fbH / scale), 0.0F, 1000.0F, 21000.0F);
        guiView = new Matrix4f().translation(0.0F, 0.0F, 10000F - 21000.0F);

        int w = guiW, h = guiH;
        int l = h / 4 + 32; // NeoForge 21.1's TitleScreen.init (vanilla has + 48; NeoForge makes room for its Mods row)
        List<Scene.Widget> ws = s.widgets;
        widget(ws, w / 2 - 100, l, 200, 20, tr("menu.singleplayer", "Singleplayer"), false, null).action = "singleplayer";
        widget(ws, w / 2 - 100, l + 24, 200, 20, tr("menu.multiplayer", "Multiplayer"), false, null).action = "multiplayer";
        widget(ws, w / 2 - 100, l + 48, 200, 20, tr("menu.online", "Minecraft Realms"), false, null);
        widget(ws, w / 2 - 100, l + 72, 200, 20, "Mods", false, null);
        l += 22;
        widget(ws, w / 2 - 124, l + 84, 20, 20, "", false, "textures/gui/sprites/icon/language.png").action = "language";
        widget(ws, w / 2 - 100, l + 84, 98, 20, tr("menu.options", "Options..."), false, null).action = "options";
        widget(ws, w / 2 + 2, l + 84, 98, 20, tr("menu.quit", "Quit Game"), true, null);
        widget(ws, w / 2 + 104, l + 84, 20, 20, "", false, "textures/gui/sprites/icon/accessibility.png").action = "accessibility";
        String credits = tr("title.credits", "Copyright Mojang AB. Do not distribute!");
        Scene.Widget cw = new Scene.Widget();
        cw.x = w - width(credits) - 2;
        cw.y = h - 10;
        cw.w = width(credits);
        cw.h = 10;
        cw.label = credits;
        ws.add(cw);

        splashVariants(w);
        for (int f = -1; f < ws.size(); f++) {
            s.frames.add(frame(f, credits));
        }
        return s;
    }

    private final Map<Scene.Widget, String> icons = new HashMap<>();

    private Scene.Widget widget(List<Scene.Widget> ws, int x, int y, int w, int h, String label, boolean quit, String icon) {
        Scene.Widget sw = new Scene.Widget();
        sw.x = x;
        sw.y = y;
        sw.w = w;
        sw.h = h;
        sw.label = label;
        sw.quit = quit;
        ws.add(sw);
        if (icon != null) {
            icons.put(sw, icon);
        }
        return sw;
    }

    /** One frame: panorama, overlay, buttons (one hovered), logo, splash, branding and copyright. */
    private List<Scene.Op> frame(int hovered, String credits) {
        List<Scene.Op> ops = new ArrayList<>();
        Scene.Op clear = new Scene.Op();
        clear.type = Scene.OP_CLEAR;
        clear.viewport = new int[]{0, 0, s.fbW, s.fbH};
        clear.scissorBox = new int[]{0, 0, s.fbW, s.fbH};
        clear.clearMask = GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT;
        ops.add(clear);
        panorama(ops);
        Quads q = new Quads();
        q.blit(0, 0, guiW, guiH, 0, 0, 1, 1, 0xFFFFFFFF);
        ops.add(op(q, "textures/gui/title/background/panorama_overlay.png", Scene.TAG_NONE));
        for (int i = 0; i < s.widgets.size() - 1; i++) {
            Scene.Widget w = s.widgets.get(i);
            String sprite = i == hovered ? "textures/gui/sprites/widget/button_highlighted.png" : "textures/gui/sprites/widget/button.png";
            q = new Quads();
            q.nineSlice(sprite, w.x, w.y, w.w, w.h);
            ops.add(op(q, sprite, Scene.TAG_NONE));
            String icon = icons.get(w);
            if (icon != null) {
                Img ic = img.get(icon);
                q = new Quads();
                // SpriteIconButton.CenteredIcon: x + width / 2 - spriteWidth / 2 (each halved on its own).
                q.blitPx(icon, w.x + w.w / 2 - ic.w / 2, w.y + w.h / 2 - ic.h / 2, 0, 0, ic.w, ic.h);
                ops.add(op(q, icon, Scene.TAG_NONE));
            } else {
                text(ops, w.label, w.x + (w.w - width(w.label)) / 2, w.y + (w.h - 8) / 2, 0xFFFFFFFF, true);
            }
        }
        // TitleScreen.render's order: the widgets, then the logo, then the splash line (drawn over a button it crosses),
        // then the branding lines.
        q = new Quads();
        // LogoRenderer: UVs in the declared texture size (256x64, 128x16), whatever the image's own resolution.
        q.blitRel(guiW / 2 - 128, 30, 0, 0, 256, 44, 256, 64);
        ops.add(op(q, "textures/gui/title/minecraft.png", Scene.TAG_LOGO));
        q = new Quads();
        q.blitRel(guiW / 2 - 64, 67, 0, 0, 128, 14, 128, 16);
        ops.add(op(q, "textures/gui/title/edition.png", Scene.TAG_LOGO));
        // Splash placeholder: the replay draws the chosen line here.
        if (!s.splashes.isEmpty()) {
            ops.addAll(s.splashes.get(0).ops);
        }
        text(ops, "NeoForge " + nfVersion + " (" + mods() + " mods)", 2, guiH - 10, 0xFFFFFFFF, true);
        text(ops, "Minecraft " + mcVersion, 2, guiH - 20, 0xFFFFFFFF, true);
        text(ops, credits, guiW - width(credits) - 2, guiH - 10, 0xFFFFFFFF, true);
        return ops;
    }

    private void panorama(List<Scene.Op> ops) {
        Matrix4f proj = new Matrix4f().setPerspective(1.4835298F, (float) s.fbW / (float) s.fbH, 0.05F, 10.0F);
        float[][][] faces = {
                {{-1, -1, 1}, {-1, 1, 1}, {1, 1, 1}, {1, -1, 1}},
                {{1, -1, 1}, {1, 1, 1}, {1, 1, -1}, {1, -1, -1}},
                {{1, -1, -1}, {1, 1, -1}, {-1, 1, -1}, {-1, -1, -1}},
                {{-1, -1, -1}, {-1, 1, -1}, {-1, 1, 1}, {-1, -1, 1}},
                {{-1, -1, -1}, {-1, -1, 1}, {1, -1, 1}, {1, -1, -1}},
                {{-1, 1, 1}, {-1, 1, -1}, {1, 1, -1}, {1, 1, 1}}};
        float[][] uv = {{0, 0}, {0, 1}, {1, 1}, {1, 0}};
        for (int j = 0; j < 4; j++) {
            int alpha = 255 / (j + 1);
            for (int k = 0; k < 6; k++) {
                Quads q = new Quads();
                for (int v = 0; v < 4; v++) {
                    q.vertex(faces[k][v][0], faces[k][v][1], faces[k][v][2], uv[v][0], uv[v][1], (alpha << 24) | 0xFFFFFF);
                }
                Scene.Op o = op(q, "textures/gui/title/background/panorama_" + k + ".png", Scene.TAG_PANORAMA);
                o.panoPass = j;
                o.colorMask = new boolean[]{true, true, true, j == 0};
                o.depthMask = false;
                set(o, "ProjMat", proj);
                set(o, "ModelViewMat", Poses.panorama(j, 10f, 0f));
                ops.add(o);
            }
        }
    }

    /** Text the way the game draws it: the shadow one pixel down and right in a quarter of the colour, then the text. */
    private void text(List<Scene.Op> ops, String str, int x, int y, int argb, boolean shadow) {
        Quads q = new Quads();
        if (shadow) {
            glyphs(q, str, x + 1, y + 1, (argb & 0xFF000000) | ((argb & 0xFCFCFC) >> 2), 0f);
        }
        glyphs(q, str, x, y, argb, 0f);
        ops.add(op(q, "textures/font/ascii.png", Scene.TAG_NONE));
    }

    private void glyphs(Quads q, String str, float x, float y, int argb, float z) {
        Img a = img.get("textures/font/ascii.png");
        int cw = a.w / 16, ch = a.h / 16;
        for (char c : str.toCharArray()) {
            int code = c < 256 ? c : '?';
            if (code != ' ') {
                float u0 = (float) ((code % 16) * cw) / a.w, v0 = (float) ((code / 16) * ch) / a.h;
                float u1 = u0 + (float) cw / a.w, v1 = v0 + (float) ch / a.h;
                q.vertex(x, y, z, u0, v0, argb);
                q.vertex(x, y + 8, z, u0, v1, argb);
                q.vertex(x + 8, y + 8, z, u1, v1, argb);
                q.vertex(x + 8, y, z, u1, v0, argb);
            }
            x += c < 256 ? advance[c] : 6;
        }
    }

    /** Today's line and the three dated ones, drawn like SplashRenderer (pose recomputed every frame). */
    private void splashVariants(int screenW) {
        if (splashes.isEmpty()) {
            return;
        }
        System.arraycopy(new float[]{1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1}, 0, s.splashBase, 0, 16);
        s.splashScreenW = screenW;
        s.splashColor = 0xFF000000;
        if (today == null) {
            today = splashes.get(ThreadLocalRandom.current().nextInt(splashes.size())); // one line per launch, kept on relayout
        }
        String[][] lines = {{String.valueOf(Scene.SPLASH_CURRENT), today}, {String.valueOf(Scene.SPLASH_CHRISTMAS), "Merry X-mas!"},
                {String.valueOf(Scene.SPLASH_NEW_YEAR), "Happy new year!"}, {String.valueOf(Scene.SPLASH_HALLOWEEN), "OOoooOOOoooo! Spooky!"}};
        for (String[] l : lines) {
            Scene.Splash sp = new Scene.Splash();
            sp.kind = Integer.parseInt(l[0]);
            sp.text = l[1];
            sp.fontWidth = width(l[1]);
            Quads q = new Quads();
            int x0 = 0 - sp.fontWidth / 2;
            glyphs(q, l[1], x0 + 1, -8 + 1, 0xFF000000 | ((0xFFFF00 & 0xFCFCFC) >> 2), 0f);
            glyphs(q, l[1], x0, -8, 0xFFFFFF00, 0.03f);
            Scene.Op o = op(q, "textures/font/ascii.png", Scene.TAG_SPLASH);
            o.local = q.positions();
            o.posAttrib = 0;
            sp.ops.add(o);
            s.splashes.add(sp);
        }
    }

    private Scene.Op op(Quads q, String texture, int tag) {
        Scene.Op o = new Scene.Op();
        o.type = Scene.OP_DRAW;
        o.tag = tag;
        o.viewport = new int[]{0, 0, s.fbW, s.fbH};
        o.scissorBox = new int[]{0, 0, s.fbW, s.fbH};
        o.depthMask = false;
        o.blend = true;
        o.srcRGB = GL_SRC_ALPHA;
        o.dstRGB = GL_ONE_MINUS_SRC_ALPHA;
        o.srcA = GL_ONE;
        o.dstA = GL_ONE_MINUS_SRC_ALPHA;
        o.eqRGB = GL_FUNC_ADD;
        o.eqA = GL_FUNC_ADD;
        o.depthFunc = GL_LEQUAL;
        o.cullMode = GL_BACK;
        o.frontFace = GL_CCW;
        o.logicOpMode = GL_COPY;
        o.program = 0;
        set(o, "ModelViewMat", guiView);
        set(o, "ProjMat", guiProj);
        Scene.Uniform cm = new Scene.Uniform();
        cm.name = "ColorModulator";
        cm.type = GL_FLOAT_VEC4;
        cm.f = new float[]{1, 1, 1, 1};
        Scene.Uniform sm = new Scene.Uniform();
        sm.name = "Sampler0";
        sm.type = GL_SAMPLER_2D;
        sm.i = new int[]{0};
        List<Scene.Uniform> us = new ArrayList<>(List.of(o.uniforms));
        us.add(cm);
        us.add(sm);
        o.uniforms = us.toArray(Scene.Uniform[]::new);
        Scene.Tex t = new Scene.Tex();
        t.unit = 0;
        t.texture = texture(texture);
        // As SimpleTexture uploads it: its .mcmeta's blur means linear filtering (the logo and edition have it), clamp
        // means clamped edges.
        JsonObject tm = texture.startsWith("textures/") ? meta(texture) : null;
        JsonObject tt = tm != null && tm.has("texture") ? tm.getAsJsonObject("texture") : null;
        boolean blur = tt != null && tt.has("blur") && tt.get("blur").getAsBoolean();
        boolean clamp = tt != null && tt.has("clamp") && tt.get("clamp").getAsBoolean();
        t.minFilter = blur ? GL_LINEAR : GL_NEAREST;
        t.magFilter = blur ? GL_LINEAR : GL_NEAREST;
        t.wrapS = clamp ? GL_CLAMP_TO_EDGE : GL_REPEAT;
        t.wrapT = clamp ? GL_CLAMP_TO_EDGE : GL_REPEAT;
        o.tex = new Scene.Tex[]{t};
        q.into(o);
        return o;
    }

    private static void set(Scene.Op o, String name, Matrix4f m) {
        List<Scene.Uniform> us = new ArrayList<>();
        for (Scene.Uniform u : o.uniforms) {
            if (!u.name.equals(name)) {
                us.add(u);
            }
        }
        Scene.Uniform u = new Scene.Uniform();
        u.name = name;
        u.type = GL_FLOAT_MAT4;
        u.f = new float[16];
        m.get(u.f);
        us.add(u);
        o.uniforms = us.toArray(Scene.Uniform[]::new);
    }

    private int texture(String key) {
        Integer known = texIndex.get(key);
        if (known != null) {
            return known;
        }
        Img i = img.get(key);
        Scene.Texture t = new Scene.Texture();
        t.w = i.w;
        t.h = i.h;
        t.internalFormat = GL_RGBA8;
        t.lw = new int[]{i.w};
        t.lh = new int[]{i.h};
        t.levels = new byte[][]{i.rgba};
        int idx = s.textures.size();
        s.textures.add(t);
        texIndex.put(key, idx);
        return idx;
    }

    /** Quads in the game's POSITION_TEX_COLOR layout (3 floats, 2 floats, 4 bytes; 24 bytes per vertex). */
    private final class Quads {
        private final List<float[]> v = new ArrayList<>();
        private final List<Integer> c = new ArrayList<>();

        void vertex(float x, float y, float z, float u, float vv, int argb) {
            v.add(new float[]{x, y, z, u, vv});
            c.add(argb);
        }

        void blit(float x0, float y0, float x1, float y1, float u0, float v0, float u1, float v1, int argb) {
            vertex(x0, y0, 0, u0, v0, argb);
            vertex(x0, y1, 0, u0, v1, argb);
            vertex(x1, y1, 0, u1, v1, argb);
            vertex(x1, y0, 0, u1, v0, argb);
        }

        void blitRel(int x, int y, int u, int vv, int w, int h, int texW, int texH) {
            blit(x, y, x + w, y + h, (float) u / texW, (float) vv / texH, (float) (u + w) / texW, (float) (vv + h) / texH, 0xFFFFFFFF);
        }

        void blitPx(String key, int x, int y, int u, int vv, int w, int h) {
            Img i = img.get(key);
            blit(x, y, x + w, y + h, (float) u / i.w, (float) vv / i.h, (float) (u + w) / i.w, (float) (vv + h) / i.h, 0xFFFFFFFF);
        }

        /** Vanilla's nine-slice for a 200x20 sprite with a 3 pixel border: corners, cropped edges and centre. */
        void nineSlice(String key, int x, int y, int w, int h) {
            Img i = img.get(key);
            int b = 3;
            int[] xs = {0, b, w - b, w}, us = {0, b, b + (w - 2 * b), i.w};
            us[2] = Math.min(us[2], i.w - b);
            int[] ys = {0, b, h - b, h}, vs = {0, b, Math.min(b + (h - 2 * b), i.h - b), i.h};
            for (int cx = 0; cx < 3; cx++) {
                for (int cy = 0; cy < 3; cy++) {
                    int dw = xs[cx + 1] - xs[cx], dh = ys[cy + 1] - ys[cy];
                    if (dw <= 0 || dh <= 0) {
                        continue;
                    }
                    int su = cx == 2 ? i.w - b : us[cx], sv = cy == 2 ? i.h - b : vs[cy];
                    blit(x + xs[cx], y + ys[cy], x + xs[cx + 1], y + ys[cy + 1], (float) su / i.w, (float) sv / i.h,
                            (float) (su + dw) / i.w, (float) (sv + dh) / i.h, 0xFFFFFFFF);
                }
            }
        }

        float[] positions() {
            float[] p = new float[v.size() * 3];
            for (int k = 0; k < v.size(); k++) {
                p[k * 3] = v.get(k)[0];
                p[k * 3 + 1] = v.get(k)[1];
                p[k * 3 + 2] = v.get(k)[2];
            }
            return p;
        }

        void into(Scene.Op o) {
            ByteBuffer vb = ByteBuffer.allocate(v.size() * 24).order(ByteOrder.nativeOrder());
            for (int k = 0; k < v.size(); k++) {
                float[] f = v.get(k);
                vb.putFloat(f[0]).putFloat(f[1]).putFloat(f[2]).putFloat(f[3]).putFloat(f[4]);
                int argb = c.get(k);
                vb.put((byte) (argb >> 16)).put((byte) (argb >> 8)).put((byte) argb).put((byte) (argb >>> 24));
            }
            o.buffers = new byte[][]{vb.array()};
            int quads = v.size() / 4;
            ByteBuffer ib = ByteBuffer.allocate(quads * 6 * 4).order(ByteOrder.nativeOrder());
            for (int k = 0; k < quads; k++) {
                int base = k * 4;
                ib.putInt(base).putInt(base + 1).putInt(base + 2).putInt(base + 2).putInt(base + 3).putInt(base);
            }
            o.indices = ib.array();
            o.mode = GL_TRIANGLES;
            o.count = quads * 6;
            o.indexType = GL_UNSIGNED_INT;
            o.attribs = new Scene.Attrib[]{attrib(0, 3, GL_FLOAT, false, 0), attrib(1, 2, GL_FLOAT, false, 12),
                    attrib(2, 4, GL_UNSIGNED_BYTE, true, 20)};
        }

        private Scene.Attrib attrib(int index, int size, int type, boolean norm, int offset) {
            Scene.Attrib a = new Scene.Attrib();
            a.index = index;
            a.size = size;
            a.type = type;
            a.normalized = norm;
            a.stride = 24;
            a.offset = offset;
            a.buffer = 0;
            return a;
        }
    }

    private static int parseInt(String s, int def) {
        try {
            return s == null ? def : Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static float parseFloat(String s, float def) {
        try {
            return s == null ? def : Float.parseFloat(s.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }
}
