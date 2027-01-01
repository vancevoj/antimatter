package ee.vance.antimatter.early;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.joml.Matrix4f;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static org.lwjgl.opengl.GL32C.*;

/**
 * The pack's FancyMenu title screen (and its Drippy Loading Screen layout) drawn in the early window, from the first
 * launch on: the layout files under {@code config/fancymenu/customization/} are read as data and laid out the way the
 * real screen places them (anchors, offsets, GUI scale), with the game's own assets for vanilla parts (resource packs
 * first). It is a {@link Scene} like {@link VanillaTitle}'s, so hover, queued clicks, the bar and the single-frame
 * hand-over work the same. Elements it cannot draw are skipped (logged once); a layout it cannot read gives the
 * vanilla-style title.
 */
public final class FancyTitle {
    /** Setting for this part ({@code boot.instantFancy}); the mod's feature line uses the same key and default. */
    public static final String KEY = "boot.instantFancy";
    public static final boolean DEFAULT_ON = true;
    /** Bumped when the early render changes, so an old verdict is checked again. */
    static final int RENDERER_VERSION = 2;
    private static final int UNSET = Integer.MIN_VALUE;

    // What a button does. The first six are the early menus' actions (Scene.Widget.action); the rest are queued
    // clicks for the real button at the hand-over (action null), kept in Widget.detail for the log.
    static final String A_NONE = "", A_SINGLEPLAYER = "singleplayer", A_MULTIPLAYER = "multiplayer", A_OPTIONS = "options",
            A_LANGUAGE = "language", A_QUIT = "quit", A_REALMS = "realms", A_MODS = "mods", A_ACCESSIBILITY = "accessibility",
            A_CREDITS = "credits", A_JOIN_LAST = "join_last_world", A_OPEN = "open:", A_LINK = "link:", A_OTHER = "other:";
    private static final Set<String> NAV = Set.of(A_SINGLEPLAYER, A_MULTIPLAYER, A_OPTIONS, A_LANGUAGE, A_QUIT, A_ACCESSIBILITY);

    private final VanillaTitle v;
    private final Path game;
    final List<FancyLayout> title;
    final List<FancyLayout> loading;
    private final Map<String, VanillaTitle.Img> files = new HashMap<>();
    /** Animated PNGs (APNG) by source, with all their frames; their first frame is also in {@link #files}. */
    private final Map<String, Apng.Anim> anims = new java.util.concurrent.ConcurrentHashMap<>();
    /** APNG files whose frames after the first are still to decode (in the background, then a relayout). */
    private final Map<String, byte[]> pendingAnims = new java.util.concurrent.ConcurrentHashMap<>();
    /** Sprite key to nine-slice {width, height, left, top, right, bottom}, absent for a stretched sprite. */
    private final Map<String, int[]> nine = new HashMap<>();
    private final Set<String> notes = new LinkedHashSet<>();
    /** Player model elements: the skin the real element drew (learned at a check), by element id. */
    private final Map<String, FancyPlayer.Skin> skins = new java.util.concurrent.ConcurrentHashMap<>();
    /** The game's entity shader (rendertype_entity_translucent) with its includes, read at load. */
    private String[] entityShader;
    private String playerName = "", playerUuid = "";
    /** Notes already in the log (layouts are built again on every relayout and for the check). */
    private final Set<String> logged = java.util.concurrent.ConcurrentHashMap.newKeySet();

    private FancyTitle(VanillaTitle v, Path game, List<FancyLayout> title, List<FancyLayout> loading) {
        this.v = v;
        this.game = game;
        this.title = title;
        this.loading = loading;
    }

    // ---------------------------------------------------------------- reading

    /** Reads the pack's title and loading layouts and their images; null when there is no layout to draw. */
    static FancyTitle load(Map<String, String> options, VanillaTitle v) {
        if (v == null) {
            return null;
        }
        try {
            Path game = Instant.game;
            Path fm = game.resolve("config").resolve("fancymenu");
            List<FancyLayout> t = FancyLayout.forScreen(fm, "title_screen", "net.minecraft.client.gui.screens.TitleScreen");
            List<FancyLayout> l = FancyLayout.forScreen(fm, "drippy_loading_overlay",
                    "de.keksuccino.drippyloadingscreen.customization.DrippyOverlayScreen");
            if (!modPresent(game, "fancymenu")) {
                t = List.of();
                l = List.of();
            } else if (!modPresent(game, "drippyloadingscreen")) {
                l = List.of();
            }
            if (t.isEmpty() && l.isEmpty()) {
                return null;
            }
            FancyTitle f = new FancyTitle(v, game, t, l);
            // The game's files are read now: the early menus close them at the hand-over, and the check builds its scene
            // after that.
            for (String k : new String[]{"textures/gui/sprites/widget/button.png", "textures/gui/sprites/widget/button_highlighted.png",
                    "textures/gui/sprites/icon/language.png", "textures/gui/sprites/icon/accessibility.png", "textures/font/ascii.png",
                    "textures/gui/title/minecraft.png", "textures/gui/title/edition.png", "textures/gui/title/background/panorama_overlay.png"}) {
                v.image(k);
            }
            for (int i = 0; i < 6; i++) {
                v.image("textures/gui/title/background/panorama_" + i + ".png");
            }
            {
                for (String k : new String[]{"textures/gui/sprites/widget/button.png", "textures/gui/sprites/widget/button_highlighted.png"}) {
                    f.readNine(k);
                }
                try {
                    byte[] mj = v.raw("assets/minecraft/textures/gui/title/mojangstudios.png");
                    if (mj != null) {
                        f.files.put("mojang", VanillaTitle.decodeImage(mj));
                    }
                } catch (RuntimeException e) {
                    f.notes.add("mojangstudios.png not readable: " + e);
                }
                for (FancyLayout lay : f.all()) {
                    for (FancyLayout.Block b : lay.blocks) {
                        for (String k : new String[]{"source", "image_path", "backgroundnormal", "backgroundhovered"}) {
                            if (k.equals("source") && !"image".equals(b.get("element_type"))) {
                                continue; // a text element's source is its text
                            }
                            String src = b.get(k);
                            if (src != null && !src.isBlank()) {
                                f.readImage(src);
                            }
                        }
                    }
                }
            }
            f.playerName = "";
            f.playerUuid = "";
            for (FancyLayout lay : t) {
                for (FancyLayout.Block b : lay.all("element")) {
                    if ("fancymenu_customization_player_entity".equals(b.get("element_type")) && !FancyPlayer.invisible(b)) {
                        FancyPlayer.Skin sk = FancyPlayer.readSkin(game.resolve(".antimatter").resolve("instant"), b.get("instance_identifier", ""), f.playerUuid);
                        if (sk != null) {
                            f.skins.put(b.get("instance_identifier", ""), sk);
                        }
                        if (f.entityShader == null) {
                            f.entityShader = GameShaders.core(v, "rendertype_entity_translucent");
                        }
                    }
                }
            }
            Instant.log("FancyMenu layouts for the early screens: title " + names(t) + ", loading " + names(l));
            f.decodeAnimationsLater();
            return f;
        } catch (Throwable e) {
            Instant.log("FancyMenu layouts not usable for the early screen, vanilla-style title instead: " + e);
            return null;
        }
    }

    /**
     * Animated images start as their first frame (so the first early frame does not wait for hundreds of frames:
     * Infinity's two APNGs have 389); the rest decode on a background thread, then the early screen is laid out again
     * with every frame.
     */
    private void decodeAnimationsLater() {
        if (pendingAnims.isEmpty()) {
            return;
        }
        Thread t = new Thread(() -> {
            try {
                long t0 = System.nanoTime();
                long bytes = 0;
                for (Map.Entry<String, byte[]> e : pendingAnims.entrySet()) {
                    Apng.Anim a = Apng.decode(e.getValue());
                    if (a != null) {
                        anims.put(e.getKey(), a);
                        bytes += a.bytes();
                    }
                }
                pendingAnims.clear();
                v.relayout();
                Instant.log(String.format(Locale.ROOT, "FancyMenu animations decoded in %.0f ms (%.1f MB of frames)",
                        (System.nanoTime() - t0) / 1e6, bytes / 1e6));
            } catch (Throwable e) {
                Instant.log("FancyMenu animations not decoded, first frames only: " + e);
            }
        }, "antimatter-fancy-anim");
        t.setDaemon(true);
        t.start();
    }

    private List<FancyLayout> all() {
        List<FancyLayout> a = new ArrayList<>(title);
        a.addAll(loading);
        return a;
    }

    private static String names(List<FancyLayout> ls) {
        List<String> n = new ArrayList<>();
        for (FancyLayout l : ls) {
            n.add(l.file.getFileName().toString());
        }
        return n.isEmpty() ? "none" : String.join(", ", n);
    }

    /** A mod jar whose file name starts with the mod's name (FancyMenu's layouts do nothing without FancyMenu). */
    static boolean modPresent(Path game, String name) {
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(game.resolve("mods"), "*.jar")) {
            for (Path p : ds) {
                if (p.getFileName().toString().toLowerCase(Locale.ROOT).startsWith(name)) {
                    return true;
                }
            }
        } catch (Exception ignored) {
            // no mods folder
        }
        return false;
    }

    private void readNine(String key) {
        try {
            JsonObject m = v.meta(key);
            if (m == null) {
                nine.put(key, new int[]{200, 20, 3, 3, 3, 3});
                return;
            }
            JsonObject sc = m.getAsJsonObject("gui").getAsJsonObject("scaling");
            if (!"nine_slice".equals(sc.get("type").getAsString())) {
                return;
            }
            int w = sc.get("width").getAsInt(), h = sc.get("height").getAsInt();
            var bo = sc.get("border");
            if (bo.isJsonPrimitive()) {
                int b = bo.getAsInt();
                nine.put(key, new int[]{w, h, b, b, b, b});
            } else {
                JsonObject o = bo.getAsJsonObject();
                nine.put(key, new int[]{w, h, o.get("left").getAsInt(), o.get("top").getAsInt(), o.get("right").getAsInt(), o.get("bottom").getAsInt()});
            }
        } catch (Exception e) {
            nine.put(key, new int[]{200, 20, 3, 3, 3, 3});
        }
    }

    /** Local files ({@code [source:local]/config/...}) and resource locations; web sources are not fetched. */
    private void readImage(String src) {
        if (files.containsKey(src)) {
            return;
        }
        VanillaTitle.Img img = null;
        try {
            String s = src.trim();
            if (s.startsWith("[source:local]")) {
                s = s.substring("[source:local]".length());
                Path p = game.resolve(s.replaceFirst("^/+", ""));
                if (Files.isRegularFile(p)) {
                    byte[] bytes = Files.readAllBytes(p);
                    Apng.Anim a = Apng.decode(bytes, 1);
                    if (a != null) {
                        anims.put(src, a);
                        pendingAnims.put(src, bytes);
                        img = new VanillaTitle.Img(a.w(), a.h(), a.frames().get(0));
                    } else {
                        img = VanillaTitle.decodeImage(bytes);
                    }
                }
            } else if (s.startsWith("[source:location]")) {
                String loc = s.substring("[source:location]".length());
                int c = loc.indexOf(':');
                String path = c < 0 ? "assets/minecraft/" + loc : "assets/" + loc.substring(0, c) + "/" + loc.substring(c + 1);
                byte[] b = v.raw(path);
                if (b != null) {
                    img = VanillaTitle.decodeImage(b);
                }
            } else if (!s.startsWith("[source:")) {
                Path p = game.resolve(s.replaceFirst("^/+", ""));
                if (Files.isRegularFile(p)) {
                    img = VanillaTitle.decodeImage(Files.readAllBytes(p));
                }
            }
        } catch (Throwable t) {
            notes.add("image not readable: " + src + " (" + t + ")");
            img = null;
        }
        if (img == null) {
            notes.add("image not readable: " + src);
        }
        files.put(src, img);
    }

    // ---------------------------------------------------------------- what the early render cannot draw

    /** Element types drawn early. */
    private static final Set<String> DRAWN = Set.of("image", "custom_button", "text_v2", "text");
    /** Vanilla widget identifiers of the title screen this knows (legacy numeric ones included at analysis). */
    private static final Set<String> VANILLA_IDS = Set.of("mc_titlescreen_singleplayer_button", "mc_titlescreen_multiplayer_button",
            "mc_titlescreen_realms_button", "titlescreen_mods_button", "forge_titlescreen_mods_button", "mc_titlescreen_language_button",
            "mc_titlescreen_options_button", "mc_titlescreen_quit_button", "mc_titlescreen_accessibility_button",
            "title_screen_copyright_button", "minecraft_logo_widget", "minecraft_splash_widget", "minecraft_branding_widget",
            "minecraft_realms_notification_icons_widget", "400282", "400306", "400330", "400354", "376388", "400388", "502388",
            "604388", "802990");

    /**
     * Without decoding anything: every visible part of the pack's title layout this cannot draw exactly as FancyMenu
     * does (an empty list means the early render can be shown before any check). Read at bootstrap.
     */
    static List<String> analyze(Path game) {
        return analyze(game, "");
    }

    /** {@code uuid}: the player's (the launch's --uuid), for the player model's learned skin. */
    static List<String> analyze(Path game, String uuid) {
        analyzeUuid = uuid;
        List<String> out = new ArrayList<>();
        Path fm = game.resolve("config").resolve("fancymenu");
        List<FancyLayout> ls = FancyLayout.forScreen(fm, "title_screen", "net.minecraft.client.gui.screens.TitleScreen");
        if (!FancyLayout.forScreen(fm, "universal_layout").isEmpty()) {
            out.add("a universal layout");
        }
        if (ls.size() > 1) {
            for (FancyLayout l : ls) {
                if (l.meta.b("randommode", false)) {
                    out.add("random layouts");
                    break;
                }
            }
        }
        try {
            // FancyMenu's global button looks (options.txt, "S:global_button_background_normal = '...';" and friends).
            Path opt = fm.resolve("options.txt");
            if (Files.isRegularFile(opt)) {
                for (String line : Files.readAllLines(opt, StandardCharsets.UTF_8)) {
                    String t = line.trim();
                    if (t.startsWith("S:global_button_") && (t.contains("background") || t.contains("label")) && !t.endsWith("'';")
                            && !t.equals("S:global_button_label_alignment = 'centered';")) {
                        out.add("FancyMenu's global button look (" + t.substring(2, t.indexOf(' ') > 0 ? t.indexOf(' ') : t.length()) + ")");
                        break;
                    }
                }
            }
        } catch (Exception e) {
            out.add("FancyMenu's options not readable");
        }
        for (FancyLayout l : ls) {
            for (FancyLayout.Block b : l.blocks) {
                String why = unsupported(game, b, VANILLA_IDS);
                if (why == null && "fancymenu_customization_player_entity".equals(b.get("element_type")) && !FancyPlayer.invisible(b)) {
                    why = FancyPlayer.unsupported(b, FancyPlayer.readSkin(game.resolve(".antimatter").resolve("instant"),
                            b.get("instance_identifier", ""), analyzeUuid));
                }
                if (why != null && !out.contains(why)) {
                    out.add(why);
                }
            }
        }
        return out;
    }

    /**
     * The same for the pack's Drippy loading layout: an empty list means its render is the pack's loading screen
     * (background colour or image, images, text, vanilla's bar and logo).
     */
    static List<String> analyzeLoading(Path game) {
        List<String> out = new ArrayList<>();
        if (!modPresent(game, "drippyloadingscreen")) {
            out.add("no Drippy Loading Screen");
            return out;
        }
        List<FancyLayout> ls = FancyLayout.forScreen(game.resolve("config").resolve("fancymenu"), "drippy_loading_overlay",
                "de.keksuccino.drippyloadingscreen.customization.DrippyOverlayScreen");
        if (ls.isEmpty()) {
            out.add("no Drippy loading layout");
        }
        for (FancyLayout l : ls) {
            for (FancyLayout.Block b : l.blocks) {
                String why = unsupported(game, b, Set.of("progress_bar", "mojang_logo"));
                if (why != null && !out.contains(why)) {
                    out.add(why);
                }
            }
        }
        return out;
    }

    private static String unsupported(Path game, FancyLayout.Block b, Set<String> vanillaIds) {
        switch (b.type) {
            case "menu_background" -> {
                if (!b.b("show_background", false)) {
                    return null;
                }
                String t = b.get("background_type", "");
                if (t.equals("color_fancymenu") || t.equals("drippy_color_background")) {
                    return null;
                }
                if (t.equals("image") && !b.b("slide", false) && !b.b("parallax", false) && staticImage(game, b.get("image_path", ""))) {
                    return null;
                }
                return "background " + t;
            }
            case "decoration_overlay" -> {
                return b.b("show_decoration_overlay", false) ? "decoration overlay " + b.get("overlay_type") : null;
            }
            case "vanilla_button" -> {
                if (b.b("is_hidden", false)) {
                    return null;
                }
                String id = b.get("instance_identifier", "");
                if (!vanillaIds.contains(id)) {
                    return "a mod's title widget (" + id + ")";
                }
                if (id.equals("minecraft_splash_widget") && !b.get("anchor_point", "vanilla").equals("vanilla")) {
                    return "a moved splash line";
                }
                return common(game, b);
            }
            case "element" -> {
                String t = b.get("element_type", "");
                if (t.equals("fancymenu_customization_player_entity")) {
                    return FancyPlayer.invisible(b) ? null : common(game, b, true);
                }
                if (!DRAWN.contains(t)) {
                    return "element " + t;
                }
                return common(game, b);
            }
            default -> {
                return null;
            }
        }
    }

    /**
     * True when the element's loading requirements hide it while nobody touches the keyboard: an "is key pressed"
     * requirement in "if" mode among the container's requirements, all of which must hold (no groups). The large test modpack's
     * "Dev Options" button shows only while Page Down is held over a button.
     */
    static boolean hiddenAtRest(FancyLayout.Block b) {
        String id = b.get("element_loading_requirement_container_identifier");
        String meta = id == null ? null : b.get("[loading_requirement_container_meta:" + id + "]");
        if (meta == null || !meta.replace(" ", "").startsWith("[groups:]")) {
            return false;
        }
        for (Map.Entry<String, String> e : b.p.entrySet()) {
            String k = e.getKey();
            if (k.startsWith("[loading_requirement:is_key_pressed][requirement_mode:if][req_id:")) {
                String req = k.substring(k.indexOf("[req_id:") + 8, k.length() - 1);
                if (meta.contains(req)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String analyzeUuid = "";

    /** Settings any element or widget can have that the early render does not follow. */
    private static String common(Path game, FancyLayout.Block b) {
        return common(game, b, false);
    }

    /** {@code player}: parallax is followed for the player model (measured), not for other elements. */
    private static String common(Path game, FancyLayout.Block b, boolean player) {
        String t = b.get("element_type", b.type);
        if (!FancyLayout.requirementsEmpty(b, "element_loading_requirement_container_identifier") && !hiddenAtRest(b)) {
            return t + " with loading requirements";
        }
        if (b.b("enable_parallax", false) && !player) {
            return t + " with parallax";
        }
        if (b.d("rotation_degrees", 0) != 0 || b.b("advanced_rotation_mode", false) || b.d("vertical_tilt_degrees", 0) != 0
                || b.d("horizontal_tilt_degrees", 0) != 0 || b.b("advanced_vertical_tilt_mode", false) || b.b("advanced_horizontal_tilt_mode", false)) {
            return t + " rotated or tilted";
        }
        if (b.b("auto_sizing", false) || b.b("sticky_anchor", false)) {
            return t + " with auto sizing or a sticky anchor";
        }
        if (b.d("label_scale", 1) != 1 || b.d("scale", 1) != 1 && t.startsWith("text")) {
            return t + " with scaled text";
        }
        for (String k : new String[]{"advanced_posx", "advanced_posy", "advanced_width", "advanced_height"}) {
            String v = b.get(k);
            if (v != null && !v.isBlank()) {
                try {
                    Integer.parseInt(v.trim());
                } catch (NumberFormatException e) {
                    return t + " with a computed position";
                }
            }
        }
        for (String k : new String[]{"label", "source"}) {
            String v = b.get(k);
            if (v != null && (v.contains("{\"placeholder\"") || (k.equals("label") || t.startsWith("text")) && v.indexOf('\u00a7') >= 0)) {
                return t + " with placeholders or formatting codes";
            }
        }
        if (t.startsWith("text") && !b.get("source_mode", "direct").equals("direct")) {
            return t + " from a file or link";
        }
        if (t.equals("image") && !staticImage(game, b.get("source", ""))) {
            return "an animated, remote or missing image (" + b.get("source", "") + ")";
        }
        for (String k : new String[]{"backgroundnormal", "backgroundhovered"}) {
            String v = b.get(k);
            if (v != null && !v.isBlank() && !staticImage(game, v)) {
                return t + " with an animated, remote or missing texture";
            }
        }
        return null;
    }

    /** A local or packed PNG or JPEG that exists (APNG, GIF and FancyMenu animations move; web images are not fetched). */
    private static boolean staticImage(Path game, String src) {
        String s = src == null ? "" : src.trim();
        String lc = s.toLowerCase(Locale.ROOT);
        if (lc.endsWith(".gif") || lc.endsWith(".fma") || s.startsWith("[source:web]")) {
            return false;
        }
        if (s.startsWith("[source:location]")) {
            return true;
        }
        s = s.startsWith("[source:local]") ? s.substring("[source:local]".length()) : s;
        if (s.isEmpty()) {
            return false;
        }
        Path p = game.resolve(s.replaceFirst("^/+", ""));
        if (!Files.isRegularFile(p)) {
            return false;
        }
        // APNG files (and APNGs named .png) are drawn with every frame (Apng); the check leaves their area out, as the
        // real one may be at another frame of the same animation.
        return true;
    }

    // ---------------------------------------------------------------- vanilla widgets of the title screen

    private static final int K_BUTTON = 0, K_ICON = 1, K_COPYRIGHT = 2, K_LOGO = 3, K_SPLASH = 4, K_BRANDING = 5, K_REALMS = 6,
            K_BAR = 7, K_MOJANG = 8;

    /** A widget of the vanilla title screen (or of the loading screen) at its vanilla place. */
    private static final class VW {
        String id, alias, legacy = "";
        int kind, x, y, w, h;
        String label = "", icon, action = A_NONE;
        boolean quit;
        // after the layout
        boolean hidden;
        FancyLayout.Block block;
    }

    private VW vw(List<VW> out, String id, int kind, int x, int y, int w, int h) {
        VW a = new VW();
        a.id = id;
        a.kind = kind;
        a.x = x;
        a.y = y;
        a.w = w;
        a.h = h;
        out.add(a);
        return a;
    }

    /** TitleScreen.init of 1.20.1 at this GUI size, with FancyMenu's widget identifiers. */
    private List<VW> titleWidgets(int w, int h) {
        List<VW> out = new ArrayList<>();
        int l = h / 4 + 48;
        boolean forge = "Forge".equals(AddOnFile.loader());
        VW a = vw(out, "mc_titlescreen_singleplayer_button", K_BUTTON, w / 2 - 100, l, 200, 20);
        a.label = v.tr("menu.singleplayer", "Singleplayer");
        a.action = A_SINGLEPLAYER;
        a = vw(out, "mc_titlescreen_multiplayer_button", K_BUTTON, w / 2 - 100, l + 24, 200, 20);
        a.label = v.tr("menu.multiplayer", "Multiplayer");
        a.action = A_MULTIPLAYER;
        a = vw(out, "mc_titlescreen_realms_button", K_BUTTON, w / 2 - 100, l + 48, forge ? 98 : 200, 20);
        a.label = v.tr("menu.online", "Minecraft Realms");
        a.action = A_REALMS;
        if (forge) {
            a = vw(out, "titlescreen_mods_button", K_BUTTON, w / 2 + 2, l + 48, 98, 20);
            a.alias = "forge_titlescreen_mods_button";
            a.label = "Mods";
            a.action = A_MODS;
        }
        a = vw(out, "mc_titlescreen_language_button", K_ICON, w / 2 - 124, l + 84, 20, 20);
        a.icon = "textures/gui/sprites/icon/language.png";
        a.label = v.tr("options.language", "Language...");
        a.action = A_LANGUAGE;
        a = vw(out, "mc_titlescreen_options_button", K_BUTTON, w / 2 - 100, l + 84, 98, 20);
        a.label = v.tr("menu.options", "Options...");
        a.action = A_OPTIONS;
        a = vw(out, "mc_titlescreen_quit_button", K_BUTTON, w / 2 + 2, l + 84, 98, 20);
        a.label = v.tr("menu.quit", "Quit Game");
        a.action = A_QUIT;
        a.quit = true;
        a = vw(out, "mc_titlescreen_accessibility_button", K_ICON, w / 2 + 104, l + 84, 20, 20);
        a.icon = "textures/gui/sprites/icon/accessibility.png";
        a.label = v.tr("options.accessibility", "Accessibility Settings...");
        a.action = A_ACCESSIBILITY;
        String credits = v.tr("title.credits", "Copyright Mojang AB. Do not distribute!");
        int cw = v.width(credits);
        a = vw(out, "title_screen_copyright_button", K_COPYRIGHT, w - cw - 2, h - 10, cw, 10);
        a.label = credits;
        a.action = A_CREDITS;
        vw(out, "minecraft_logo_widget", K_LOGO, w / 2 - 128, 30, 256, 51);
        vw(out, "minecraft_splash_widget", K_SPLASH, w / 2 + 123 - 50, 69 - 20, 100, 40);
        vw(out, "minecraft_branding_widget", K_BRANDING, 2, h - 20, 150, 19);
        vw(out, "minecraft_realms_notification_icons_widget", K_REALMS, w / 2 + 97, l + 49, 50, 18);
        return out;
    }

    /**
     * Layouts made before FancyMenu named the vanilla widgets refer to some of them by a number: the widget's x and y
     * written one after the other, taken at a 1000 x 1000 GUI (checked against real layouts: language 376388,
     * accessibility 604388).
     */
    private void legacyIds(List<VW> ws) {
        List<VW> ref = titleWidgets(1000, 1000);
        for (int i = 0; i < ws.size(); i++) {
            VW r = ref.get(i);
            if (r.kind == K_BUTTON || r.kind == K_ICON || r.kind == K_COPYRIGHT) {
                ws.get(i).legacy = r.x + "" + r.y;
            }
        }
    }

    private static VW find(List<VW> ws, String id) {
        for (VW a : ws) {
            if (id.equals(a.id) || id.equals(a.alias) || id.equals(a.legacy)) {
                return a;
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- layout

    /** One element of the layout (custom element or a vanilla widget's entry), placed. */
    private static final class El {
        FancyLayout.Block b;
        String id = "";
        VW vw;
        int x, y, w, h;
        boolean placed, placing;
    }

    private final class Placer {
        final int gw, gh;
        final Map<String, El> byId = new HashMap<>();

        Placer(int gw, int gh) {
            this.gw = gw;
            this.gh = gh;
        }

        void add(El e) {
            if (!e.id.isEmpty()) {
                byId.put(e.id, e);
            }
        }

        void place(El e) {
            if (e.placed) {
                return;
            }
            if (e.placing) {
                throw new IllegalStateException("anchor loop at " + e.id);
            }
            e.placing = true;
            FancyLayout.Block b = e.b;
            int w = b == null ? e.vw.w : b.i("width", e.vw != null ? e.vw.w : 0);
            int h = b == null ? e.vw.h : b.i("height", e.vw != null ? e.vw.h : 0);
            int x, y;
            String anchor = b == null ? "vanilla" : b.get("anchor_point", "top-left");
            if (anchor.equals("vanilla") && e.vw != null) {
                x = e.vw.x;
                y = e.vw.y;
                w = e.vw.w;
                h = e.vw.h;
            } else {
                x = b.i("x", 0);
                y = b.i("y", 0);
                if (anchor.equals("element")) {
                    El o = byId.get(b.get("anchor_point_element", ""));
                    if (o != null) {
                        place(o);
                        x += o.x;
                        y += o.y;
                    }
                } else {
                    int[] a = anchorPoint(anchor, gw, gh);
                    x += a[0];
                    y += a[1];
                }
                int aw = b.i("advanced_width", UNSET), ah = b.i("advanced_height", UNSET);
                if (aw != UNSET) {
                    w = aw;
                }
                if (ah != UNSET) {
                    h = ah;
                }
                if (b.b("stretch_x", false)) {
                    x = 0;
                    w = gw;
                }
                if (b.b("stretch_y", false)) {
                    y = 0;
                    h = gh;
                }
                // Advanced positioning: an absolute GUI position (measured: the large test modpack's logo, advanced_posy = -3).
                int ax = b.i("advanced_posx", UNSET), ay = b.i("advanced_posy", UNSET);
                if (ax != UNSET) {
                    x = ax;
                }
                if (ay != UNSET) {
                    y = ay;
                }
                if (b.b("stay_on_screen", false)) {
                    // Kept on screen with a 2 pixel gap (measured on the large test modpack's version text).
                    if (x + w > gw - 2) {
                        x = gw - 2 - w;
                    }
                    if (x < 2) {
                        x = 2;
                    }
                    if (y + h > gh - 2) {
                        y = gh - 2 - h;
                    }
                    if (y < 2) {
                        y = 2;
                    }
                }
            }
            e.x = x;
            e.y = y;
            e.w = w;
            e.h = h;
            e.placed = true;
            e.placing = false;
        }
    }

    /** The anchor's point on the screen; the element's top-left corner is offset from it by (x, y). */
    static int[] anchorPoint(String anchor, int gw, int gh) {
        return switch (anchor) {
            case "top-centered" -> new int[]{gw / 2, 0};
            case "top-right" -> new int[]{gw, 0};
            case "mid-left" -> new int[]{0, gh / 2};
            case "mid-centered" -> new int[]{gw / 2, gh / 2};
            case "mid-right" -> new int[]{gw, gh / 2};
            case "bottom-left" -> new int[]{0, gh};
            case "bottom-centered" -> new int[]{gw / 2, gh};
            case "bottom-right" -> new int[]{gw, gh};
            default -> new int[]{0, 0};
        };
    }

    /**
     * The GUI scale the layout forces: {@code setscale} as given, {@code autoscale} scales it by how much smaller the
     * window is than the size the layout was made at (the tighter of width and height) [est: one pack measured, where
     * both give the same number].
     */
    static double layoutScale(List<FancyLayout> ls, double vanillaScale, int fbW, int fbH) {
        double set = 0;
        int bw = 0, bh = 0;
        for (FancyLayout l : ls) {
            for (FancyLayout.Block b : l.all("customization")) {
                String a = b.get("action", "");
                if (a.equals("setscale")) {
                    set = b.d("scale", 0);
                } else if (a.equals("autoscale")) {
                    bw = b.i("basewidth", 0);
                    bh = b.i("baseheight", 0);
                }
            }
        }
        double s = set > 0 ? set : vanillaScale;
        if (bw > 0 && bh > 0) {
            s = s * Math.min((double) fbW / bw, (double) fbH / bh);
        }
        return s > 0 ? s : vanillaScale;
    }

    /** Vanilla's GUI scale for this window and the options (Window.calculateScale). */
    static int vanillaScale(int fbW, int fbH, Map<String, String> options) {
        int opt = parseInt(options.get("guiScale"), 0);
        boolean unicode = "true".equals(options.get("forceUnicodeFont"));
        int scale = 1;
        while (scale != opt && scale < fbW && scale < fbH && fbW / (scale + 1) >= 320 && fbH / (scale + 1) >= 240) {
            scale++;
        }
        if (unicode && scale % 2 != 0) {
            scale++;
        }
        return scale;
    }

    /**
     * The GUI size while a layout auto-scales: one more than the whole part, even when the division is exact (measured:
     * 1280 x 720 at scale 4/3 gives a 961 x 541 GUI on the large test modpack, where Window.setGuiScale gives 960 x 540). With a
     * fixed scale alone it is Window.setGuiScale's size (measured: Infinity, scale 2 at 1280 x 720, 640 x 360; one more
     * stretched its background and moved its bottom lines by two window pixels).
     */
    static int layoutGuiSize(List<FancyLayout> ls, int fb, double scale) {
        for (FancyLayout l : ls) {
            for (FancyLayout.Block b : l.all("customization")) {
                if (b.get("action", "").equals("autoscale")) {
                    return (int) (fb / scale) + 1;
                }
            }
        }
        return guiSize(fb, scale);
    }

    /** Window.setGuiScale: the GUI size rounds up. */
    static int guiSize(int fb, double scale) {
        int i = (int) (fb / scale);
        return fb / scale > i ? i + 1 : i;
    }

    // ---------------------------------------------------------------- the title scene

    /** The title screen as FancyMenu would draw it in this window; null when the layout cannot be drawn. */
    synchronized Scene build(int fbW, int fbH, int winW, int winH, Map<String, String> options) {
        return build(fbW, fbH, winW, winH, options, false);
    }

    /** For the check: animated images with their first frame only (their area is left out of the compare anyway). */
    private boolean stillFrames;

    synchronized Scene build(int fbW, int fbH, int winW, int winH, Map<String, String> options, boolean still) {
        stillFrames = still;
        try {
            return buildTitle(fbW, fbH, winW, winH, options);
        } finally {
            stillFrames = false;
        }
    }

    private Scene buildTitle(int fbW, int fbH, int winW, int winH, Map<String, String> options) {
        if (title.isEmpty()) {
            return null;
        }
        double scale = layoutScale(title, vanillaScale(fbW, fbH, options), fbW, fbH);
        int gw = layoutGuiSize(title, fbW, scale), gh = layoutGuiSize(title, fbH, scale);
        Canvas c = new Canvas(fbW, fbH, winW, winH, scale, gw, gh);
        c.s.panoramaSpeed = parseFloat(options.get("panoramaScrollSpeed"), 1f);
        c.s.label = v.mods();
        c.s.fancy = names(title);

        List<VW> vws = titleWidgets(gw, gh);
        legacyIds(vws);
        Placer pl = new Placer(gw, gh);
        List<El> custom = new ArrayList<>();
        Map<VW, El> vanillaEl = new HashMap<>();
        boolean behind = false;
        FancyLayout.Block background = null;
        for (FancyLayout lay : title) {
            if (lay == title.get(0)) {
                behind = lay.meta.b("render_custom_elements_behind_vanilla", false);
            }
            for (FancyLayout.Block b : lay.blocks) {
                switch (b.type) {
                    case "menu_background" -> {
                        if (b.b("show_background", false)) {
                            background = b;
                        }
                    }
                    case "vanilla_button" -> {
                        String id = b.get("instance_identifier", "");
                        VW a = find(vws, id);
                        if (a == null) {
                            if (!b.b("is_hidden", false)) {
                                notes.add("a mod's title widget is not drawn early: " + id);
                            }
                            continue;
                        }
                        a.block = b;
                        // Loading requirements: hidden while no key is held (see hiddenAtRest); others are not followed and
                        // make the layout need a passing check (analyze), so hiding is the guess here.
                        a.hidden = b.b("is_hidden", false) || !FancyLayout.requirementsEmpty(b, "element_loading_requirement_container_identifier");
                        El e = new El();
                        e.b = b;
                        e.id = id;
                        e.vw = a;
                        vanillaEl.put(a, e);
                        pl.add(e);
                    }
                    case "element" -> {
                        El e = new El();
                        e.b = b;
                        e.id = b.get("instance_identifier", "");
                        custom.add(e);
                        pl.add(e);
                    }
                    default -> {
                        // customization, decoration_overlay (all off in real packs: string lights, snow...), scroll lists
                    }
                }
            }
            for (FancyLayout.Block b : lay.all("decoration_overlay")) {
                if (b.b("show_decoration_overlay", false)) {
                    notes.add("decoration overlay not drawn early: " + b.get("overlay_type"));
                }
            }
        }
        for (VW a : vws) {
            El e = vanillaEl.get(a);
            if (e == null) {
                e = new El();
                e.vw = a;
                e.id = a.id;
                vanillaEl.put(a, e);
                pl.add(e);
            }
        }
        for (El e : vanillaEl.values()) {
            pl.place(e);
        }
        for (El e : custom) {
            pl.place(e);
        }

        // Clickable things, in draw order (the hit test takes the last drawn, so it is reversed below).
        List<Drawable> draw = new ArrayList<>();
        List<Drawable> vanillaDraw = new ArrayList<>();
        for (VW a : vws) {
            if (!a.hidden && a.kind != K_REALMS) {
                vanillaDraw.add(new Drawable(vanillaEl.get(a), a));
            }
        }
        List<Drawable> customDraw = new ArrayList<>();
        for (El e : custom) {
            String type = e.b.get("element_type", "");
            if (!FancyLayout.requirementsEmpty(e.b, "element_loading_requirement_container_identifier")) {
                notes.add("element with loading requirements not drawn early: " + type + " " + e.id);
                continue;
            }
            if (e.b.get("disappearance_delay", "no_delay").equals("no_delay") || e.b.get("disappearance_delay").isEmpty()) {
                if (type.equals("image") || type.equals("custom_button") || type.equals("text_v2") || type.equals("text")) {
                    customDraw.add(new Drawable(e, null));
                } else if (type.equals("fancymenu_customization_player_entity")) {
                    if (FancyPlayer.invisible(e.b)) {
                        continue;
                    }
                    FancyPlayer fp = entityShader == null ? null : FancyPlayer.of(e.b, skins.get(e.id), playerName);
                    if (fp == null) {
                        // A visible model this cannot draw: the screen would not be the pack's, so no early screen.
                        notes.add("element not drawn early: " + FancyPlayer.unsupported(e.b, skins.get(e.id)));
                        missingPlayer = true;
                        continue;
                    }
                    Drawable d = new Drawable(e, null);
                    d.player = fp;
                    customDraw.add(d);
                } else {
                    notes.add("element not drawn early: " + type);
                }
            }
        }
        if (behind) {
            draw.addAll(customDraw);
            draw.addAll(vanillaDraw);
        } else {
            draw.addAll(vanillaDraw);
            draw.addAll(customDraw);
        }
        List<Drawable> clickable = new ArrayList<>();
        for (int i = draw.size() - 1; i >= 0; i--) {
            Drawable d = draw.get(i);
            if (d.clickable()) {
                clickable.add(d);
                Scene.Widget sw = new Scene.Widget();
                sw.x = d.e.x;
                sw.y = d.e.y;
                sw.w = d.e.w;
                sw.h = d.e.h;
                sw.id = d.e.id;
                sw.label = d.label();
                sw.detail = d.action();
                sw.action = NAV.contains(sw.detail) ? sw.detail : null;
                sw.quit = A_QUIT.equals(sw.detail);
                sw.tooltip = d.e.b != null && present(d.e.b.get("description"));
                c.s.widgets.add(sw);
            }
        }
        boolean splash = false;
        for (Drawable d : vanillaDraw) {
            splash |= d.vw.kind == K_SPLASH;
        }
        if (splash && !"true".equals(options.get("hideSplashTexts"))) {
            splashVariants(c, gw);
        }
        for (int f = -1; f < clickable.size(); f++) {
            Drawable hovered = f < 0 ? null : clickable.get(f);
            c.begin();
            c.clear(0, 0, 0, 0);
            background(c, background);
            for (Drawable d : draw) {
                d.draw(c, d == hovered);
            }
            c.s.frames.add(c.end());
        }
        for (String n : notes) {
            if (logged.add(n)) {
                Instant.log("FancyMenu early screen: " + n);
            }
        }
        notes.clear();
        if (missingPlayer) {
            missingPlayer = false;
            return null;
        }
        return c.s;
    }

    /** The menu background: FancyMenu's own when one is on, else the vanilla panorama (resource packs first). */
    private void background(Canvas c, FancyLayout.Block b) {
        String type = b == null ? "" : b.get("background_type", "");
        switch (type) {
            case "color_fancymenu", "drippy_color_background" -> c.fill(0, 0, c.gw, c.gh, color(b.get("color", "#000000"), 0xFF000000));
            case "image" -> {
                String src = b.get("image_path", b.get("source", ""));
                VanillaTitle.Img img = files.get(src);
                if (img == null) {
                    panorama(c);
                    return;
                }
                boolean keep = false;
                for (FancyLayout lay : title) {
                    for (FancyLayout.Block cb : lay.all("customization")) {
                        if ("backgroundoptions".equals(cb.get("action"))) {
                            keep = cb.b("keepaspectratio", false);
                        }
                    }
                }
                if (keep) {
                    // Cover the screen, keeping the image's aspect (cropped at the sides or top and bottom).
                    double sw = (double) c.gw / img.w(), sh = (double) c.gh / img.h(), k = Math.max(sw, sh);
                    double w = img.w() * k, h = img.h() * k;
                    c.image(src, img, (float) ((c.gw - w) / 2), (float) ((c.gh - h) / 2), (float) w, (float) h, 0xFFFFFFFF);
                } else {
                    c.image(src, img, 0, 0, c.gw, c.gh, 0xFFFFFFFF);
                }
            }
            default -> {
                if (b != null) {
                    notes.add("background not drawn early: " + type + " (the vanilla panorama instead)");
                }
                panorama(c);
            }
        }
    }

    private void panorama(Canvas c) {
        Matrix4f proj = new Matrix4f().setPerspective(1.4835298F, (float) c.s.fbW / (float) c.s.fbH, 0.05F, 10.0F);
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
                String key = "textures/gui/title/background/panorama_" + k + ".png";
                c.close();
                Canvas.Batch q = c.batch(key, v.image(key));
                for (int n = 0; n < 4; n++) {
                    q.vertex(faces[k][n][0], faces[k][n][1], faces[k][n][2], uv[n][0], uv[n][1], (alpha << 24) | 0xFFFFFF);
                }
                Scene.Op o = c.flush(Scene.TAG_PANORAMA);
                o.panoPass = j;
                o.colorMask = new boolean[]{true, true, true, j == 0};
                Canvas.set(o, "ProjMat", proj);
                Canvas.set(o, "ModelViewMat", Poses.panorama(j, 10f, 0f));
            }
        }
        String ov = "textures/gui/title/background/panorama_overlay.png";
        c.image(ov, v.image(ov), 0, 0, c.gw, c.gh, 0xFFFFFFFF);
    }

    /** Something drawn on the title: a vanilla widget (vw set) or a layout element. */
    private boolean missingPlayer;

    private final class Drawable {
        final El e;
        final VW vw;
        FancyPlayer player;

        Drawable(El e, VW vw) {
            this.e = e;
            this.vw = vw;
        }

        String type() {
            return vw != null ? "vanilla" : e.b.get("element_type", "");
        }

        boolean clickable() {
            if (vw != null) {
                return vw.kind == K_BUTTON || vw.kind == K_ICON || vw.kind == K_COPYRIGHT;
            }
            return type().equals("custom_button");
        }

        String label() {
            if (vw != null) {
                String l = e.b != null && e.b.get("label") != null ? e.b.get("label") : vw.label;
                return plain(l);
            }
            return plain(e.b.get("label", ""));
        }

        String action() {
            String custom = e.b == null ? null : actionOf(e.b);
            if (custom != null) {
                return custom;
            }
            return vw != null ? vw.action : A_NONE;
        }

        float opacity() {
            return e.b == null ? 1f : (float) Math.max(0, Math.min(1, e.b.d("base_opacity", 1)));
        }

        void draw(Canvas c, boolean hovered) {
            if (vw != null) {
                switch (vw.kind) {
                    case K_BUTTON, K_ICON -> button(c, hovered);
                    case K_COPYRIGHT -> {
                        int a = alpha(opacity());
                        c.text(label(), e.x, e.y, 0xFFFFFF | a, true);
                        if (hovered) {
                            c.underline(label(), e.x, e.y, 0xFFFFFF | a, true);
                        }
                    }
                    case K_LOGO -> {
                        int x = e.x, y = e.y;
                        c.image("textures/gui/title/minecraft.png", v.image("textures/gui/title/minecraft.png"), x, y, 256, 44, 0, 0, 1, 44f / 64f, 0xFFFFFFFF);
                        c.image("textures/gui/title/edition.png", v.image("textures/gui/title/edition.png"), x + 64, y + 37, 128, 14, 0, 0, 1, 14f / 16f, 0xFFFFFFFF);
                    }
                    case K_SPLASH -> c.splashPlaceholder();
                    case K_BRANDING -> {
                        if ("Forge".equals(AddOnFile.loader())) c.text("Forge (" + v.mods() + " mods)", e.x, e.y + 10, 0xFFFFFFFF, true);
                        c.text("Minecraft " + v.mcVersion(), e.x, e.y, 0xFFFFFFFF, true);
                    }
                    default -> {
                    }
                }
                return;
            }
            switch (type()) {
                case "image" -> image(c);
                case "custom_button" -> button(c, hovered);
                case "text_v2", "text" -> text(c);
                case "fancymenu_customization_player_entity" -> c.player(e.x, e.y, player);
                default -> {
                }
            }
        }

        private void image(Canvas c) {
            String src = e.b.get("source", "");
            VanillaTitle.Img img = files.get(src);
            if (img == null) {
                return;
            }
            int tint = color(e.b.get("image_tint", "#FFFFFF"), 0xFFFFFFFF);
            int argb = (tint & 0xFFFFFF) | alpha(opacity() * (((tint >>> 24) & 0xFF) / 255f));
            if (anims.containsKey(src)) {
                c.animated(src, anims.get(src), e.x, e.y, e.w, e.h, argb);
            } else if (e.b.b("nine_slice_texture", false)) {
                int bx = e.b.i("nine_slice_texture_border_x", 5), by = e.b.i("nine_slice_texture_border_y", 5);
                c.nineSlice(src, img, e.x, e.y, e.w, e.h, new int[]{img.w(), img.h(), bx, by, bx, by}, argb);
            } else if (e.b.b("repeat_texture", false)) {
                c.tiled(src, img, e.x, e.y, e.w, e.h, argb);
            } else {
                c.image(src, img, e.x, e.y, e.w, e.h, argb);
            }
        }

        private void button(Canvas c, boolean hovered) {
            FancyLayout.Block b = e.b;
            float op = opacity();
            int a = alpha(op);
            String bg = null;
            if (b != null) {
                bg = hovered && present(b.get("backgroundhovered")) ? b.get("backgroundhovered") : b.get("backgroundnormal");
            }
            boolean transparent = b != null && b.b("transparent_background", false);
            VanillaTitle.Img img = present(bg) ? files.get(bg) : null;
            if (img != null && anims.containsKey(bg)) {
                c.animated(bg, anims.get(bg), e.x, e.y, e.w, e.h, 0xFFFFFF | a);
            } else if (img != null) {
                if (b.b("nine_slice_custom_background", false)) {
                    int bx = b.i("nine_slice_border_x", 5), by = b.i("nine_slice_border_y", 5);
                    c.nineSlice(bg, img, e.x, e.y, e.w, e.h, new int[]{img.w(), img.h(), bx, by, bx, by}, 0xFFFFFF | a);
                } else {
                    c.image(bg, img, e.x, e.y, e.w, e.h, 0xFFFFFF | a);
                }
            } else if (!transparent) {
                String sprite = hovered ? "textures/gui/sprites/widget/button_highlighted.png" : "textures/gui/sprites/widget/button.png";
                c.nineSlice(sprite, v.image(sprite), e.x, e.y, e.w, e.h, nine.getOrDefault(sprite, new int[]{200, 20, 3, 3, 3, 3}), 0xFFFFFF | a);
            }
            if (vw != null && vw.kind == K_ICON) {
                // SpriteIconButton.CenteredIcon: the 15 x 15 icon centred over the background (FancyMenu's texture
                // replaces the background only), no text.
                VanillaTitle.Img ic = v.image(vw.icon);
                if (ic != null) {
                    c.image(vw.icon, ic, e.x + e.w / 2 - 15 / 2, e.y + e.h / 2 - 15 / 2, 15, 15, 0xFFFFFF | a);
                }
                if (b == null || !present(b.get("label"))) {
                    return;
                }
            }
            String label = label();
            if (!label.isEmpty()) {
                int color = 0xFFFFFF;
                if (b != null && present(b.get("label_base_color"))) {
                    color = color(b.get("label_base_color"), 0xFFFFFFFF) & 0xFFFFFF;
                }
                if (hovered && b != null && present(b.get("label_hover_color"))) {
                    color = color(b.get("label_hover_color"), 0xFFFFFFFF) & 0xFFFFFF;
                }
                boolean shadow = b == null || b.b("label_shadow", true);
                c.buttonText(label, e.x, e.y, e.w, e.h, color | (Math.max(1, (int) Math.ceil(op * 255f)) << 24), shadow,
                        hovered && b != null && b.b("underline_label_on_hover", false), vw == null);
            }
        }

        private void text(Canvas c) {
            String src = e.b.get("source", "");
            if (src.contains("{\"placeholder\"")) {
                notes.add("text with placeholders not drawn early: " + e.id);
                return;
            }
            int color = color(e.b.get("base_color", "#FFFFFFFF"), 0xFFFFFFFF);
            color = (color & 0xFFFFFF) | alpha(opacity() * (((color >>> 24) & 0xFF) / 255f));
            boolean shadow = e.b.b("shadow", true);
            int border = e.b.i("text_border", 2), spacing = e.b.i("line_spacing", 2);
            int y = e.y + border + 1;
            for (String raw : src.replace("%n%", "\n").split("\n")) {
                String line = markdownPlain(raw);
                c.text(line, e.x + border + 1, y, color, shadow);
                y += 9 + spacing;
            }
        }
    }

    private static boolean present(String s) {
        return s != null && !s.isBlank();
    }

    /** The first action of a button's FancyMenu action script, mapped to early navigation; null when it has none. */
    static String actionOf(FancyLayout.Block b) {
        String block = b.get("button_element_executable_block_identifier");
        if (block == null) {
            return null;
        }
        String list = b.get("[executable_block:" + block + "][type:generic]");
        if (list == null) {
            return null;
        }
        int at = list.indexOf("[executables:");
        if (at < 0) {
            return null;
        }
        String ids = list.substring(at + "[executables:".length(), list.indexOf(']', at));
        for (String id : ids.split(";")) {
            if (id.isBlank()) {
                continue;
            }
            String prefix = "[executable_action_instance:" + id.trim() + "][action_type:";
            for (Map.Entry<String, String> en : b.p.entrySet()) {
                if (en.getKey().startsWith(prefix)) {
                    String type = en.getKey().substring(prefix.length(), en.getKey().length() - 1);
                    return mapAction(type, en.getValue());
                }
            }
        }
        return null;
    }

    static String mapAction(String type, String value) {
        String val = value == null ? "" : value.trim();
        switch (type) {
            case "opengui" -> {
                String lc = val.toLowerCase(Locale.ROOT);
                if (lc.equals("select_world_screen") || lc.endsWith(".selectworldscreen")) {
                    return A_SINGLEPLAYER;
                }
                if (lc.equals("join_multiplayer_screen") || lc.endsWith(".joinmultiplayerscreen")) {
                    return A_MULTIPLAYER;
                }
                if (lc.equals("options_screen") || lc.endsWith(".optionsscreen")) {
                    return A_OPTIONS;
                }
                if (lc.equals("language_select_screen") || lc.endsWith(".languageselectscreen")) {
                    return A_LANGUAGE;
                }
                if (lc.equals("accessibility_options_screen") || lc.endsWith(".accessibilityoptionsscreen")) {
                    return A_ACCESSIBILITY;
                }
                if (lc.endsWith(".modlistscreen")) {
                    return A_MODS;
                }
                return A_OPEN + val;
            }
            case "join_last_world" -> {
                return A_JOIN_LAST;
            }
            case "openlink" -> {
                return A_LINK + val;
            }
            case "quitgame" -> {
                return A_QUIT;
            }
            default -> {
                return A_OTHER + type;
            }
        }
    }

    // ---------------------------------------------------------------- the loading screen (Drippy Loading Screen)

    /**
     * The pack's loading screen (a Drippy Loading Screen layout) for this window, with the progress bar where the layout
     * puts it ({@link Scene#loadBar}); null when the pack has none.
     */
    synchronized Scene loading(int fbW, int fbH, int winW, int winH, Map<String, String> options) {
        if (loading.isEmpty()) {
            return null;
        }
        double scale = layoutScale(loading, vanillaScale(fbW, fbH, options), fbW, fbH);
        int gw = layoutGuiSize(loading, fbW, scale), gh = layoutGuiSize(loading, fbH, scale);
        Canvas c = new Canvas(fbW, fbH, winW, winH, scale, gw, gh);
        c.s.screenClass = "loading";
        c.s.fancy = names(loading);
        int j2 = (int) (gw * 0.5), k2 = (int) (gh * 0.5);
        double d1 = Math.min(gw * 0.75, gh) * 0.25;
        int i1 = (int) (d1 * 0.5);
        double d0 = d1 * 4.0;
        int j1 = (int) (d0 * 0.5);
        int k1 = (int) (gh * 0.8325);
        List<VW> vws = new ArrayList<>();
        vw(vws, "mojang_logo", K_MOJANG, j2 - j1, k2 - i1, j1 * 2, (int) d1);
        vw(vws, "progress_bar", K_BAR, gw / 2 - j1, k1 - 5, j1 * 2, 10);
        Placer pl = new Placer(gw, gh);
        List<El> custom = new ArrayList<>();
        Map<VW, El> vanillaEl = new HashMap<>();
        FancyLayout.Block background = null;
        for (FancyLayout lay : loading) {
            for (FancyLayout.Block b : lay.blocks) {
                if (b.type.equals("menu_background") && b.b("show_background", false)) {
                    background = b;
                } else if (b.type.equals("vanilla_button")) {
                    VW a = find(vws, b.get("instance_identifier", ""));
                    if (a != null) {
                        a.hidden = b.b("is_hidden", false);
                        El e = new El();
                        e.b = b;
                        e.vw = a;
                        e.id = a.id;
                        vanillaEl.put(a, e);
                        pl.add(e);
                    }
                } else if (b.type.equals("element")) {
                    El e = new El();
                    e.b = b;
                    e.id = b.get("instance_identifier", "");
                    custom.add(e);
                    pl.add(e);
                }
            }
        }
        for (VW a : vws) {
            if (!vanillaEl.containsKey(a)) {
                El e = new El();
                e.vw = a;
                e.id = a.id;
                vanillaEl.put(a, e);
                pl.add(e);
            }
        }
        for (El e : vanillaEl.values()) {
            pl.place(e);
        }
        for (El e : custom) {
            pl.place(e);
        }
        c.begin();
        int brand = "true".equals(options.get("darkMojangStudiosBackground")) ? 0xFF000000 : 0xFFEF323D;
        c.clear(((brand >> 16) & 0xFF) / 255f, ((brand >> 8) & 0xFF) / 255f, (brand & 0xFF) / 255f, 1f);
        if (background != null) {
            String type = background.get("background_type", "");
            if (type.equals("color_fancymenu") || type.equals("drippy_color_background")) {
                c.fill(0, 0, gw, gh, color(background.get("color", "#000000"), 0xFF000000));
            } else if (type.equals("image") && files.get(background.get("image_path", "")) != null) {
                String src = background.get("image_path", "");
                c.image(src, files.get(src), 0, 0, gw, gh, 0xFFFFFFFF);
            } else {
                notes.add("loading background not drawn early: " + type);
            }
        }
        VW logo = vws.get(0);
        El le = vanillaEl.get(logo);
        VanillaTitle.Img mj = files.get("mojang");
        if (!logo.hidden && mj != null) {
            // LoadingOverlay: the two halves of mojangstudios.png, added onto the background.
            c.additive = true;
            c.image("mojang", mj, le.x, le.y, j1, (int) d1, -0.0625f / 120f, 0, (120 - 0.0625f) / 120f, 0.5f, 0xFFFFFFFF);
            c.image("mojang", mj, le.x + j1, le.y, j1, (int) d1, 0.0625f / 120f, 0.5f, (120 + 0.0625f) / 120f, 1f, 0xFFFFFFFF);
            c.additive = false;
        }
        for (El e : custom) {
            Drawable d = new Drawable(e, null);
            String type = d.type();
            if (type.equals("image") || type.equals("text_v2") || type.equals("text")) {
                d.draw(c, false);
            } else {
                notes.add("loading screen element not drawn early: " + type);
            }
        }
        c.s.frames.add(c.end());
        VW bar = vws.get(1);
        El be = vanillaEl.get(bar);
        if (!bar.hidden) {
            c.s.loadBar = new int[]{be.x, be.y, be.x + be.w, be.y + be.h};
        }
        for (String n : notes) {
            if (logged.add(n)) {
                Instant.log("Drippy early loading screen: " + n);
            }
        }
        notes.clear();
        return c.s;
    }

    // ---------------------------------------------------------------- splash line

    /** Today's line and the three dated ones, drawn like SplashRenderer (pose recomputed every frame by the replay). */
    private void splashVariants(Canvas c, int screenW) {
        String today = v.todaySplash();
        if (today == null) {
            return;
        }
        Scene s = c.s;
        System.arraycopy(new float[]{1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1}, 0, s.splashBase, 0, 16);
        s.splashScreenW = screenW;
        s.splashColor = 0xFF000000;
        String[][] lines = {{String.valueOf(Scene.SPLASH_CURRENT), today}, {String.valueOf(Scene.SPLASH_CHRISTMAS), "Merry X-mas!"},
                {String.valueOf(Scene.SPLASH_NEW_YEAR), "Happy new year!"}, {String.valueOf(Scene.SPLASH_HALLOWEEN), "OOoooOOOoooo! Spooky!"}};
        for (String[] l : lines) {
            Scene.Splash sp = new Scene.Splash();
            sp.kind = Integer.parseInt(l[0]);
            sp.text = l[1];
            sp.fontWidth = v.width(l[1]);
            c.begin();
            c.close();
            Canvas.Batch q = c.batch("textures/font/ascii.png", v.image("textures/font/ascii.png"));
            int x0 = -sp.fontWidth / 2;
            c.glyphs(q, l[1], x0 + 1, -8 + 1, 0xFF000000 | ((0xFFFF00 & 0xFCFCFC) >> 2), 0f);
            c.glyphs(q, l[1], x0, -8, 0xFFFFFF00, 0.03f);
            float[] local = q.positions();
            Scene.Op o = c.flush(Scene.TAG_SPLASH);
            o.local = local;
            o.posAttrib = 0;
            sp.ops.addAll(c.end());
            s.splashes.add(sp);
        }
    }

    // ---------------------------------------------------------------- drawing

    /** Builds ops in the game's POSITION_TEX_COLOR layout with vanilla's GUI projection, one scene at a time. */
    private final class Canvas {
        final Scene s = new Scene();
        final int gw, gh;
        final Matrix4f proj, view;
        private final Map<String, Integer> tex = new HashMap<>();
        private List<Scene.Op> ops;
        private Batch open;
        boolean additive;

        Canvas(int fbW, int fbH, int winW, int winH, double scale, int gw, int gh) {
            s.synthetic = true;
            // Read by the relayout test (Instant.modsChanged): the mod count and language this was drawn with.
            s.label = v.mods();
            s.langVersion = v.langVersion();
            s.fbW = fbW;
            s.fbH = fbH;
            s.winW = winW;
            s.winH = winH;
            s.guiScale = scale;
            s.guiW = gw;
            s.guiH = gh;
            s.barRows = (int) Math.ceil(scale);
            s.screenClass = "net.minecraft.client.gui.screens.TitleScreen";
            this.gw = gw;
            this.gh = gh;
            Scene.Program p = new Scene.Program();
            p.shaderTypes = new int[]{GL_VERTEX_SHADER, GL_FRAGMENT_SHADER};
            p.sources = new String[]{v.vsh(), v.fsh()};
            p.attribNames = new String[]{"Position", "UV0", "Color"};
            p.attribLocs = new int[]{0, 1, 2};
            s.programs.add(p);
            proj = new Matrix4f().setOrtho(0.0F, (float) (fbW / scale), (float) (fbH / scale), 0.0F, 1000.0F, 21000.0F);
            view = new Matrix4f().translation(0.0F, 0.0F, 10000F - 21000.0F);
        }

        void begin() {
            ops = new ArrayList<>();
            open = null;
        }

        List<Scene.Op> end() {
            close();
            List<Scene.Op> o = ops;
            ops = null;
            return o;
        }

        void clear(float r, float g, float b, float a) {
            close();
            Scene.Op o = new Scene.Op();
            o.type = Scene.OP_CLEAR;
            o.viewport = new int[]{0, 0, s.fbW, s.fbH};
            o.scissorBox = new int[]{0, 0, s.fbW, s.fbH};
            o.clearMask = GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT;
            o.clearColor = new float[]{r, g, b, a};
            ops.add(o);
        }

        final class Batch {
            final String key;
            final boolean add;
            final List<float[]> vs = new ArrayList<>();
            final List<Integer> cs = new ArrayList<>();

            Batch(String key, boolean add) {
                this.key = key;
                this.add = add;
            }

            void vertex(float x, float y, float z, float u, float vv, int argb) {
                vs.add(new float[]{x, y, z, u, vv});
                cs.add(argb);
            }

            void quad(float x0, float y0, float x1, float y1, float u0, float v0, float u1, float v1, int argb) {
                vertex(x0, y0, 0, u0, v0, argb);
                vertex(x0, y1, 0, u0, v1, argb);
                vertex(x1, y1, 0, u1, v1, argb);
                vertex(x1, y0, 0, u1, v0, argb);
            }

            float[] positions() {
                float[] p = new float[vs.size() * 3];
                for (int k = 0; k < vs.size(); k++) {
                    p[k * 3] = vs.get(k)[0];
                    p[k * 3 + 1] = vs.get(k)[1];
                    p[k * 3 + 2] = vs.get(k)[2];
                }
                return p;
            }
        }

        /** The open batch for this texture (a new one when the texture or blend changes). */
        Batch batch(String key, VanillaTitle.Img img) {
            if (open != null && open.key.equals(key) && open.add == additive) {
                return open;
            }
            close();
            texture(key, img);
            open = new Batch(key, additive);
            return open;
        }

        private void close() {
            if (open != null && !open.vs.isEmpty()) {
                flush(Scene.TAG_NONE);
            }
            open = null;
        }

        /** Turns the open batch into an op and returns it. */
        Scene.Op flush(int tag) {
            Batch b = open;
            open = null;
            Scene.Op o = new Scene.Op();
            o.type = Scene.OP_DRAW;
            o.tag = tag;
            o.viewport = new int[]{0, 0, s.fbW, s.fbH};
            o.scissorBox = new int[]{0, 0, s.fbW, s.fbH};
            o.depthMask = false;
            o.blend = true;
            o.srcRGB = GL_SRC_ALPHA;
            o.dstRGB = b.add ? GL_ONE : GL_ONE_MINUS_SRC_ALPHA;
            o.srcA = GL_ONE;
            o.dstA = b.add ? GL_ONE : GL_ONE_MINUS_SRC_ALPHA;
            o.eqRGB = GL_FUNC_ADD;
            o.eqA = GL_FUNC_ADD;
            o.depthFunc = GL_LEQUAL;
            o.cullMode = GL_BACK;
            o.frontFace = GL_CCW;
            o.logicOpMode = GL_COPY;
            o.program = 0;
            set(o, "ModelViewMat", view);
            set(o, "ProjMat", proj);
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
            t.texture = tex.get(b.key);
            t.minFilter = GL_NEAREST;
            t.magFilter = GL_NEAREST;
            t.wrapS = GL_REPEAT;
            t.wrapT = GL_REPEAT;
            o.tex = new Scene.Tex[]{t};
            ByteBuffer vb = ByteBuffer.allocate(b.vs.size() * 24).order(ByteOrder.nativeOrder());
            for (int k = 0; k < b.vs.size(); k++) {
                float[] f = b.vs.get(k);
                vb.putFloat(f[0]).putFloat(f[1]).putFloat(f[2]).putFloat(f[3]).putFloat(f[4]);
                int argb = b.cs.get(k);
                vb.put((byte) (argb >> 16)).put((byte) (argb >> 8)).put((byte) argb).put((byte) (argb >>> 24));
            }
            o.buffers = new byte[][]{vb.array()};
            int quads = b.vs.size() / 4;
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
            ops.add(o);
            return o;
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

        static void set(Scene.Op o, String name, Matrix4f m) {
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

        private void texture(String key, VanillaTitle.Img img) {
            if (tex.containsKey(key)) {
                return;
            }
            Scene.Texture t = new Scene.Texture();
            if (img == null) {
                img = new VanillaTitle.Img(1, 1, new byte[]{-1, -1, -1, -1});
            }
            t.w = img.w();
            t.h = img.h();
            t.internalFormat = GL_RGBA8;
            t.lw = new int[]{img.w()};
            t.lh = new int[]{img.h()};
            t.levels = new byte[][]{img.rgba()};
            tex.put(key, s.textures.size());
            s.textures.add(t);
        }

        // ---- primitives

        void fill(float x0, float y0, float x1, float y1, int argb) {
            batch("white", null).quad(x0, y0, x1, y1, 0, 0, 1, 1, argb);
        }

        void image(String key, VanillaTitle.Img img, float x, float y, float w, float h, int argb) {
            image(key, img, x, y, w, h, 0, 0, 1, 1, argb);
        }

        void image(String key, VanillaTitle.Img img, float x, float y, float w, float h, float u0, float v0, float u1, float v1, int argb) {
            if (img == null || w <= 0 || h <= 0) {
                return;
            }
            batch(key, img).quad(x, y, x + w, y + h, u0, v0, u1, v1, argb);
        }

        /** An animated image: its own op, one texture per frame, the replay picks the frame by time. */
        void animated(String key, Apng.Anim a, float x, float y, float w, float h, int argb) {
            close();
            int[] texs = new int[stillFrames ? 1 : a.frames().size()];
            int[] ends = new int[texs.length];
            int t = 0;
            for (int f = 0; f < texs.length; f++) {
                texture(key + "#" + f, new VanillaTitle.Img(a.w(), a.h(), a.frames().get(f)));
                texs[f] = tex.get(key + "#" + f);
                t += a.delayMs()[f];
                ends[f] = t;
            }
            batch(key + "#0", null).quad(x, y, x + w, y + h, 0, 0, 1, 1, argb);
            Scene.Op o = flush(Scene.TAG_NONE);
            o.animTex = texs;
            o.animEnd = ends;
            s.animated.add(new int[]{(int) Math.floor(x), (int) Math.floor(y), (int) Math.ceil(x + w), (int) Math.ceil(y + h)});
        }

        void tiled(String key, VanillaTitle.Img img, int x, int y, int w, int h, int argb) {
            if (img == null) {
                return;
            }
            Batch q = batch(key, img);
            for (int i = 0; i < w; i += img.w()) {
                int tw = Math.min(img.w(), w - i);
                for (int j = 0; j < h; j += img.h()) {
                    int th = Math.min(img.h(), h - j);
                    q.quad(x + i, y + j, x + i + tw, y + j + th, 0, 0, (float) tw / img.w(), (float) th / img.h(), argb);
                }
            }
        }

        /** GuiGraphics.blitSprite with a sub-rectangle given in the sprite's declared size (sw x sh). */
        private void sub(Batch q, int sw, int sh, int u, int vv, int x, int y, int w, int h, int argb) {
            if (w <= 0 || h <= 0) {
                return;
            }
            q.quad(x, y, x + w, y + h, (float) u / sw, (float) vv / sh, (float) (u + w) / sw, (float) (vv + h) / sh, argb);
        }

        private void tile(Batch q, int x, int y, int w, int h, int u, int vv, int spw, int sph, int sw, int sh, int argb) {
            if (w <= 0 || h <= 0 || spw <= 0 || sph <= 0) {
                return;
            }
            for (int i = 0; i < w; i += spw) {
                int j = Math.min(spw, w - i);
                for (int k = 0; k < h; k += sph) {
                    int l = Math.min(sph, h - k);
                    sub(q, sw, sh, u, vv, x + i, y + k, j, l, argb);
                }
            }
        }

        /** GuiGraphics.blitNineSlicedSprite, quad for quad (corners, tiled edges and centre). ns = {w, h, l, t, r, b}. */
        void nineSlice(String key, VanillaTitle.Img img, int x, int y, int width, int height, int[] ns, int argb) {
            if (img == null) {
                return;
            }
            Batch q = batch(key, img);
            int sw = ns[0], sh = ns[1];
            int i = Math.min(ns[2], width / 2), j = Math.min(ns[4], width / 2), k = Math.min(ns[3], height / 2), l = Math.min(ns[5], height / 2);
            if (width == sw && height == sh) {
                sub(q, sw, sh, 0, 0, x, y, width, height, argb);
            } else if (height == sh) {
                sub(q, sw, sh, 0, 0, x, y, i, height, argb);
                tile(q, x + i, y, width - j - i, height, i, 0, sw - j - i, sh, sw, sh, argb);
                sub(q, sw, sh, sw - j, 0, x + width - j, y, j, height, argb);
            } else if (width == sw) {
                sub(q, sw, sh, 0, 0, x, y, width, k, argb);
                tile(q, x, y + k, width, height - l - k, 0, k, sw, sh - l - k, sw, sh, argb);
                sub(q, sw, sh, 0, sh - l, x, y + height - l, width, l, argb);
            } else {
                sub(q, sw, sh, 0, 0, x, y, i, k, argb);
                tile(q, x + i, y, width - j - i, k, i, 0, sw - j - i, k, sw, sh, argb);
                sub(q, sw, sh, sw - j, 0, x + width - j, y, j, k, argb);
                sub(q, sw, sh, 0, sh - l, x, y + height - l, i, l, argb);
                tile(q, x + i, y + height - l, width - j - i, l, i, sh - l, sw - j - i, l, sw, sh, argb);
                sub(q, sw, sh, sw - j, sh - l, x + width - j, y + height - l, j, l, argb);
                tile(q, x, y + k, i, height - l - k, 0, k, i, sh - l - k, sw, sh, argb);
                tile(q, x + i, y + k, width - j - i, height - l - k, i, k, sw - j - i, sh - l - k, sw, sh, argb);
                tile(q, x + width - j, y + k, i, height - l - k, sw - j, k, j, sh - l - k, sw, sh, argb);
            }
        }

        /** Font.drawInternal: shadow first (a quarter of the colour, one pixel down and right), then the text. */
        void text(String str, float x, float y, int argb, boolean shadow) {
            if (str.isEmpty()) {
                return;
            }
            if ((argb & 0xFC000000) == 0) {
                argb |= 0xFF000000;
            }
            Batch q = batch("textures/font/ascii.png", v.image("textures/font/ascii.png"));
            if (shadow) {
                glyphs(q, str, x + 1, y + 1, (argb & 0xFF000000) | ((argb & 0xFCFCFC) >> 2), 0f);
            }
            glyphs(q, str, x, y, argb, 0f);
        }

        /** The underline vanilla draws for a hovered plain text button (shadow and text). */
        void underline(String str, float x, float y, int argb, boolean shadow) {
            int w = v.width(str);
            if (shadow) {
                fill(x, y + 9, x + w + 1, y + 10, (argb & 0xFF000000) | ((argb & 0xFCFCFC) >> 2));
            }
            fill(x - 1, y + 8, x + w, y + 9, argb);
        }

        void glyphs(Batch q, String str, float x, float y, int argb, float z) {
            VanillaTitle.Img a = v.image("textures/font/ascii.png");
            int cw = a.w() / 16, ch = a.h() / 16;
            for (char c : str.toCharArray()) {
                int code = c < 256 ? c : '?';
                if (code != ' ') {
                    float u0 = (float) ((code % 16) * cw) / a.w(), v0 = (float) ((code / 16) * ch) / a.h();
                    float u1 = u0 + (float) cw / a.w(), v1 = v0 + (float) ch / a.h();
                    q.vertex(x, y, z, u0, v0, argb);
                    q.vertex(x, y + 8, z, u0, v1, argb);
                    q.vertex(x + 8, y + 8, z, u1, v1, argb);
                    q.vertex(x + 8, y, z, u1, v0, argb);
                }
                x += v.advance(c);
            }
        }

        /** AbstractWidget.renderScrollingString with the 2 pixel inset buttons use (text centred, or clipped if too wide). */
        void buttonText(String label, int x, int y, int w, int h, int argb, boolean shadow, boolean underline, boolean fancyButton) {
            int minX = x + 2, maxX = x + w - 2, minY = y, maxY = y + h;
            int tw = v.width(label);
            int ty = (minY + maxY - 9) / 2 + 1;
            int cx = (minX + maxX) / 2;
            float tx;
            if (tw > maxX - minX) {
                tx = minX; // the real one scrolls the text back and forth inside the button
            } else if (fancyButton) {
                // FancyMenu's own buttons centre the label as x + (width - text width) / 2 in integers (measured on
                // the large test modpack's Quick-join: one window pixel left of vanilla's centring for an odd text width).
                tx = x + (w - tw) / 2;
            } else {
                cx = Math.max(minX + tw / 2, Math.min(maxX - tw / 2, cx));
                tx = cx - tw / 2;
            }
            text(label, tx, ty, argb, shadow);
            if (underline) {
                underline(label, tx, ty, argb, shadow);
            }
        }

        // ---- the player model element

        private int entityProgram = -1;
        private final PlayerModelMesh[] meshes = new PlayerModelMesh[2];

        /** The model (the game's entity shader, vertices written every frame from the cursor) and its name tag. */
        void player(int ex, int ey, FancyPlayer fp) {
            close();
            if (entityProgram < 0) {
                Scene.Program p = new Scene.Program();
                p.shaderTypes = new int[]{GL_VERTEX_SHADER, GL_FRAGMENT_SHADER};
                p.sources = entityShader.clone();
                p.attribNames = new String[]{"Position", "Color", "UV0", "UV1", "UV2", "Normal"};
                p.attribLocs = new int[]{0, 1, 2, 3, 4, 5};
                entityProgram = s.programs.size();
                s.programs.add(p);
            }
            int idx = fp.skin.slim() ? 1 : 0;
            if (meshes[idx] == null) {
                meshes[idx] = new PlayerModelMesh(fp.skin.slim());
            }
            PlayerModelMesh mesh = meshes[idx];
            final int gwF = gw, ghF = gh;
            Scene.Op o = new Scene.Op();
            o.type = Scene.OP_DRAW;
            o.viewport = new int[]{0, 0, s.fbW, s.fbH};
            o.scissorBox = new int[]{0, 0, s.fbW, s.fbH};
            o.blend = true;
            o.srcRGB = GL_SRC_ALPHA;
            o.dstRGB = GL_ONE_MINUS_SRC_ALPHA;
            o.srcA = GL_ONE;
            o.dstA = GL_ONE_MINUS_SRC_ALPHA;
            o.eqRGB = GL_FUNC_ADD;
            o.eqA = GL_FUNC_ADD;
            o.depthTest = true;
            o.depthFunc = GL_LEQUAL;
            o.depthMask = true;
            o.cull = false;
            o.cullMode = GL_BACK;
            o.frontFace = GL_CCW;
            o.logicOpMode = GL_COPY;
            o.program = entityProgram;
            set(o, "ModelViewMat", view);
            set(o, "ProjMat", proj);
            List<Scene.Uniform> us = new ArrayList<>(List.of(o.uniforms));
            us.add(vec("ColorModulator", 1, 1, 1, 1));
            // The lights the real element was drawn with, learned with its skin (the live title's are not the inventory
            // lights the element sets: measured on the large test modpack, ambient light only on the faces in view).
            us.add(vec("Light0_Direction", fp.skin.light0().clone()));
            us.add(vec("Light1_Direction", fp.skin.light1().clone()));
            us.add(vec("FogStart", Float.MAX_VALUE));
            us.add(vec("FogEnd", 1));
            us.add(vec("FogColor", 0, 0, 0, 0));
            us.add(integer("FogShape", 0));
            us.add(sampler("Sampler0", 0));
            us.add(sampler("Sampler1", 1));
            us.add(sampler("Sampler2", 2));
            o.uniforms = us.toArray(Scene.Uniform[]::new);
            texture("skin:" + idx, new VanillaTitle.Img(64, 64, fp.skin.rgba()));
            texture("overlay", overlayTexture());
            texture("lightmap", whiteTexture(16));
            o.tex = new Scene.Tex[]{tex(0, "skin:" + idx), tex(1, "overlay"), tex(2, "lightmap")};
            ByteBuffer vb = ByteBuffer.allocate(PlayerModelMesh.VERTICES * PlayerModelMesh.STRIDE).order(ByteOrder.nativeOrder());
            fp.pose(mesh, ex, ey, gwF, ghF, gwF / 2f, ghF / 2f, vb);
            o.buffers = new byte[][]{vb.array()};
            o.dynamic = (mx, my, ms, out) -> fp.pose(mesh, ex, ey, gwF, ghF, Float.isNaN(mx) ? gwF / 2f : mx, Float.isNaN(my) ? ghF / 2f : my, out.order(ByteOrder.nativeOrder()));
            quadIndices(o, PlayerModelMesh.VERTICES / 4);
            o.attribs = new Scene.Attrib[]{attribute(0, 3, GL_FLOAT, false, false, 0), attribute(1, 4, GL_UNSIGNED_BYTE, true, false, 12),
                    attribute(2, 2, GL_FLOAT, false, false, 16), attribute(3, 2, GL_SHORT, false, true, 24),
                    attribute(4, 2, GL_SHORT, false, true, 28), attribute(5, 3, GL_BYTE, true, false, 32)};
            ops.add(o);
            if (fp.showName && !fp.name.isEmpty()) {
                nameTag(ex, ey, fp);
            }
        }

        /** EntityRenderer.renderNameTag: the name see-through at alpha 0x20 with a quarter-black box, then plain. */
        private void nameTag(int ex, int ey, FancyPlayer fp) {
            List<float[]> quads = FancyPlayer.nameQuads(v, fp.name);
            List<float[]> glyphs = quads.subList(0, quads.size() - 1);
            float[] box = quads.get(quads.size() - 1);
            nameOp(ex, ey, fp, glyphs, "textures/font/ascii.png", 0x20FFFFFF);
            nameOp(ex, ey, fp, List.of(box), "white", 0x3F000000);
            nameOp(ex, ey, fp, glyphs, "textures/font/ascii.png", 0xFFFFFFFF);
        }

        private void nameOp(int ex, int ey, FancyPlayer fp, List<float[]> quads, String texKey, int argb) {
            VanillaTitle.Img font = v.image("textures/font/ascii.png");
            Batch q = batch(texKey, texKey.equals("white") ? null : font);
            float cw = font.w() / 16f, ch = font.h() / 16f;
            for (float[] g : quads) {
                int code = (int) g[4];
                float u0 = 0, v0 = 0, u1 = 1, v1 = 1;
                if (code >= 0) {
                    u0 = (code % 16) * cw / font.w();
                    v0 = (code / 16) * ch / font.h();
                    u1 = u0 + cw / font.w();
                    v1 = v0 + ch / font.h();
                }
                q.quad(g[0], g[1], g[2], g[3], u0, v0, u1, v1, argb);
            }
            float[] local = q.positions();
            final int gwF = gw, ghF = gh;
            Scene.Op o = flush(Scene.TAG_NONE);
            org.joml.Vector3f t = new org.joml.Vector3f();
            o.dynamic = (mx, my, ms, out) -> {
                Matrix4f m = fp.namePose(ex, ey, gwF, ghF, Float.isNaN(mx) ? gwF / 2f : mx, Float.isNaN(my) ? ghF / 2f : my);
                out.order(ByteOrder.nativeOrder());
                for (int i = 0; i < local.length / 3; i++) {
                    m.transformPosition(local[i * 3], local[i * 3 + 1], local[i * 3 + 2], t);
                    out.putFloat(i * 24, t.x).putFloat(i * 24 + 4, t.y).putFloat(i * 24 + 8, t.z);
                }
            };
            ByteBuffer init = ByteBuffer.wrap(o.buffers[0]).order(ByteOrder.nativeOrder());
            o.dynamic.fill(gwF / 2f, ghF / 2f, 0, init);
        }

        private Scene.Uniform vec(String name, float... f) {
            Scene.Uniform u = new Scene.Uniform();
            u.name = name;
            u.type = f.length == 1 ? GL_FLOAT : f.length == 3 ? GL_FLOAT_VEC3 : GL_FLOAT_VEC4;
            u.f = f;
            return u;
        }

        private Scene.Uniform integer(String name, int value) {
            Scene.Uniform u = new Scene.Uniform();
            u.name = name;
            u.type = GL_INT;
            u.i = new int[]{value};
            return u;
        }

        private Scene.Uniform sampler(String name, int unit) {
            Scene.Uniform u = new Scene.Uniform();
            u.name = name;
            u.type = GL_SAMPLER_2D;
            u.i = new int[]{unit};
            return u;
        }

        private Scene.Tex tex(int unit, String key) {
            Scene.Tex t = new Scene.Tex();
            t.unit = unit;
            t.texture = tex.get(key);
            t.minFilter = GL_NEAREST;
            t.magFilter = GL_NEAREST;
            t.wrapS = GL_REPEAT;
            t.wrapT = GL_REPEAT;
            return t;
        }

        private void quadIndices(Scene.Op o, int quads) {
            ByteBuffer ib = ByteBuffer.allocate(quads * 6 * 4).order(ByteOrder.nativeOrder());
            for (int k = 0; k < quads; k++) {
                int base = k * 4;
                ib.putInt(base).putInt(base + 1).putInt(base + 2).putInt(base + 2).putInt(base + 3).putInt(base);
            }
            o.indices = ib.array();
            o.mode = GL_TRIANGLES;
            o.count = quads * 6;
            o.indexType = GL_UNSIGNED_INT;
        }

        private Scene.Attrib attribute(int index, int size, int type, boolean norm, boolean integer, int offset) {
            Scene.Attrib a = new Scene.Attrib();
            a.index = index;
            a.size = size;
            a.type = type;
            a.normalized = norm;
            a.integer = integer;
            a.stride = PlayerModelMesh.STRIDE;
            a.offset = offset;
            a.buffer = 0;
            return a;
        }

        /** The replay draws the chosen splash line where this op stands. */
        void splashPlaceholder() {
            if (s.splashes.isEmpty()) {
                return;
            }
            close();
            ops.addAll(s.splashes.get(0).ops);
        }
    }

    /** OverlayTexture: red hurt rows on top, white with falling alpha below (the model uses texel 0,10: white, opaque). */
    static VanillaTitle.Img overlayTexture() {
        byte[] px = new byte[16 * 16 * 4];
        for (int i = 0; i < 16; i++) {
            for (int j = 0; j < 16; j++) {
                int o = (i * 16 + j) * 4;
                if (i < 8) {
                    px[o] = (byte) 255;
                    px[o + 3] = (byte) 178;
                } else {
                    px[o] = px[o + 1] = px[o + 2] = (byte) 255;
                    px[o + 3] = (byte) (int) ((1.0F - j / 15.0F * 0.75F) * 255.0F);
                }
            }
        }
        return new VanillaTitle.Img(16, 16, px);
    }

    /** The lightmap at the title: white (the game fills it white and updates it only in a world; measured). */
    static VanillaTitle.Img whiteTexture(int n) {
        byte[] px = new byte[n * n * 4];
        java.util.Arrays.fill(px, (byte) 255);
        return new VanillaTitle.Img(n, n, px);
    }

    /**
     * A player model element's skin as the real element drew it (from a capture of the real title); kept per player.
     * Returns true when it differs from the skin known before (the verdict then no longer applies).
     */
    boolean learnSkin(String elementId, byte[] rgba, boolean slim, float[] light0, float[] light1) {
        FancyPlayer.Skin old = skins.get(elementId);
        FancyPlayer.Skin now = new FancyPlayer.Skin(rgba, slim, light0, light1);
        skins.put(elementId, now);
        try {
            FancyPlayer.writeSkin(game.resolve(".antimatter").resolve("instant"), elementId, playerUuid, now);
        } catch (Exception e) {
            Instant.log("could not keep the player model's skin: " + e);
        }
        return old == null || old.slim() != slim || !java.util.Arrays.equals(old.rgba(), rgba)
                || !java.util.Arrays.equals(old.light0(), light0) || !java.util.Arrays.equals(old.light1(), light1);
    }

    /** Visible player model elements of the title layout (ids), whose skin the check learns from the real title. */
    List<String> playerElements() {
        List<String> out = new ArrayList<>();
        for (FancyLayout lay : title) {
            for (FancyLayout.Block b : lay.all("element")) {
                if ("fancymenu_customization_player_entity".equals(b.get("element_type")) && !FancyPlayer.invisible(b)) {
                    out.add(b.get("instance_identifier", ""));
                }
            }
        }
        return out;
    }

    // ---------------------------------------------------------------- text helpers

    /** Removes formatting codes (section sign and a letter). */
    static String plain(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '§' && i + 1 < s.length()) {
                i++;
                continue;
            }
            b.append(c);
        }
        return b.toString();
    }

    /** Markdown marks FancyMenu's text element reads, removed (bold, italics, headings, code). */
    static String markdownPlain(String s) {
        String t = plain(s);
        t = t.replaceFirst("^#{1,3}\\s+", "");
        return t.replace("**", "").replace("__", "").replace("`", "");
    }

    /** FancyMenu colours: #RRGGBB or #RRGGBBAA. Returns ARGB. */
    static int color(String hex, int def) {
        if (hex == null) {
            return def;
        }
        String h = hex.trim().replace("#", "");
        try {
            if (h.length() == 6) {
                return 0xFF000000 | Integer.parseInt(h, 16);
            }
            if (h.length() == 8) {
                long v = Long.parseLong(h, 16);
                int rgb = (int) (v >>> 8) & 0xFFFFFF;
                int a = (int) (v & 0xFF);
                return (a << 24) | rgb;
            }
        } catch (NumberFormatException ignored) {
            // default
        }
        return def;
    }

    private static int alpha(float f) {
        return Math.max(0, Math.min(255, Math.round(f * 255f))) << 24;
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
