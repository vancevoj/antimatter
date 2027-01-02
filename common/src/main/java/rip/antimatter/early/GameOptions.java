package rip.antimatter.early;

import rip.antimatter.core.Config;
import rip.antimatter.core.Feature;
import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.GameSettings;
import org.lwjgl.opengl.Display;
import java.util.*;

/** The boundary between the common controls and the settings of this client. */
public final class GameOptions {
    private static boolean rebuild, reload, resize, changed, fullscreenMode;
    private static final String[] CLOUDS = {"false", "fast", "true"};
    private static final Set<String> EXTRA = Old.set("screenEffectScale", "entityDistanceScaling", "fovEffectScale",
            "glintSpeed", "glintStrength", "menuBackgroundBlurriness", "biomeBlendRadius", "resolution", "prioritizeChunkUpdates", "showAutosaveIndicator");
    private static final Map<String, String> DEFAULTS = new LinkedHashMap<>();
    static {
        for (NavOptions.Opt o : NavOptions.video(1)) DEFAULTS.put(o.key, o.def);
        DEFAULTS.put("biomeBlendRadius", "2");
        DEFAULTS.put("resolution", "");
    }

    static String normal(String key) { return DEFAULTS.getOrDefault(key, ""); }
    private GameOptions() {}

    public static int integer(String key, int normal, int lo, int hi) {
        try { return Old.clamp(Integer.parseInt(Config.text(key, "")), lo, hi); }
        catch (NumberFormatException missing) { return normal; }
    }

    public static float number(String key, float normal, float lo, float hi) {
        try {
            float f = Float.parseFloat(Config.text(key, ""));
            return Float.isFinite(f) ? Old.clamp(f, lo, hi) : normal;
        } catch (NumberFormatException missing) { return normal; }
    }

    public static boolean flag(String key, boolean normal) {
        return Boolean.parseBoolean(Config.text(key, String.valueOf(normal)));
    }

    static Map<String, String> snapshot() {
        Map<String, String> state = new LinkedHashMap<>();
        GameSettings o = Minecraft.getMinecraft().gameSettings;
        state.put("graphicsMode", o.fancyGraphics ? "1" : "0");
        state.put("renderDistance", String.valueOf(o.renderDistanceChunks));
        state.put("renderClouds", CLOUDS[Old.clamp(o.clouds, 0, 2)]);
        state.put("ao", String.valueOf(o.ambientOcclusion));
        state.put("maxFps", String.valueOf(o.limitFramerate));
        state.put("enableVsync", String.valueOf(o.enableVsync));
        state.put("bobView", String.valueOf(o.viewBobbing));
        state.put("guiScale", String.valueOf(o.guiScale));
        state.put("attackIndicator", String.valueOf(o.attackIndicator));
        state.put("gamma", String.valueOf(o.gammaSetting));
        state.put("fullscreen", String.valueOf(o.fullScreen));
        state.put("particles", String.valueOf(o.particleSetting));
        state.put("mipmapLevels", String.valueOf(o.mipmapLevels));
        state.put("entityShadows", String.valueOf(o.entityShadows));
        state.put("anaglyph", String.valueOf(o.anaglyph));
        state.put("useVbo", String.valueOf(o.useVbo));
        state.put("fov", String.valueOf((o.fovSetting - 70) / 40));
        state.put("mouseSensitivity", String.valueOf(o.mouseSensitivity));
        state.put("invertYMouse", String.valueOf(o.invertMouse));
        state.put("lang", o.language);
        state.put("showSubtitles", String.valueOf(o.showSubtitles));
        state.put("autoJump", String.valueOf(o.autoJump));
        state.put("realmsNotifications", String.valueOf(o.realmsNotifications));
        state.put("touchscreen", String.valueOf(o.touchscreen));
        state.put("narrator", String.valueOf(o.narrator));
        state.put("chatOpacity", String.valueOf(o.chatOpacity));
        state.put("chatVisibility", String.valueOf(o.chatVisibility.getChatVisibility()));
        state.put("mainHand", o.mainHand == net.minecraft.util.EnumHandSide.LEFT ? "left" : "right");
        state.put("reducedDebugInfo", String.valueOf(o.reducedDebugInfo));
        for (String k : EXTRA) state.put(k, Config.text(k, normal(k)));
        return state;
    }

    /** Extra video controls have no options.txt field and live in the mod's file. */
    static void set(String key, String value) {
        Minecraft mc = Minecraft.getMinecraft();
        GameSettings o = mc.gameSettings;
        boolean yes = "true".equals(value);
        int i = (int) NavOptions.d(value);
        float f = (float) NavOptions.d(value);
        changed = true;
        switch (key) {
            case "graphicsMode":
                boolean fancy = !"FAST".equals(value) && !"0".equals(value);
                rebuild |= o.fancyGraphics != fancy;
                o.fancyGraphics = fancy;
                break;
            case "renderDistance":
                int d = Old.clamp(i, 2, NavOptions.maxDistance());
                rebuild |= o.renderDistanceChunks != d;
                o.renderDistanceChunks = d;
                break;
            case "renderClouds":
                o.clouds = "FANCY".equals(value) || yes ? 2 : "fast".equalsIgnoreCase(value) ? 1 : 0;
                break;
            case "ao":
                rebuild |= o.ambientOcclusion != i;
                o.ambientOcclusion = Old.clamp(i, 0, 2);
                break;
            case "maxFps": o.limitFramerate = FpsCap.value(FpsCap.step(i)); break;
            case "enableVsync":
                o.enableVsync = yes;
                Display.setVSyncEnabled(yes);
                break;
            case "bobView": o.viewBobbing = yes; break;
            case "guiScale":
                resize |= o.guiScale != i;
                o.guiScale = i;
                break;
            case "attackIndicator": o.attackIndicator = i; break;
            case "gamma": o.gammaSetting = f; break;
            case "fullscreen":
                if (yes != mc.isFullScreen()) mc.toggleFullscreen();
                o.fullScreen = mc.isFullScreen();
                break;
            case "particles":
                o.particleSetting = "MINIMAL".equals(value) ? 2 : "DECREASED".equals(value) ? 1 : Old.clamp(i, 0, 2);
                break;
            case "mipmapLevels":
                if (o.mipmapLevels != i) {
                    o.mipmapLevels = i;
                    mc.getTextureMapBlocks().setMipmapLevels(i);
                    reload = true;
                }
                break;
            case "entityShadows": o.entityShadows = yes; break;
            case "anaglyph":
                reload |= yes != o.anaglyph;
                o.anaglyph = yes;
                break;
            case "useVbo":
                rebuild |= yes != o.useVbo;
                o.useVbo = yes;
                break;
            case "fov": o.fovSetting = f * 40 + 70; break;
            case "mouseSensitivity": o.mouseSensitivity = f; break;
            case "invertYMouse": o.invertMouse = yes; break;
            case "touchscreen": o.touchscreen = yes; break;
            case "autoJump": o.autoJump = yes; break;
            case "chatColors": o.chatColours = yes; break;
            case "chatLinks": o.chatLinks = yes; break;
            case "chatLinksPrompt": o.chatLinksPrompt = yes; break;
            case "chatOpacity": o.chatOpacity = f; break;
            case "chatWidth": o.chatWidth = f; break;
            case "chatScale": o.chatScale = f; break;
            case "chatHeightFocused": o.chatHeightFocused = f; break;
            case "chatHeightUnfocused": o.chatHeightUnfocused = f; break;
            case "realmsNotifications": o.realmsNotifications = yes; break;
            case "narrator": o.narrator = Old.clamp(i, 0, 3); break;
            case "chatVisibility": o.chatVisibility = net.minecraft.entity.player.EntityPlayer.EnumChatVisibility.getEnumChatVisibility(i); break;
            case "reducedDebugInfo": o.reducedDebugInfo = yes; break;
            case "mainHand": o.mainHand = value.contains("left") ? net.minecraft.util.EnumHandSide.LEFT : net.minecraft.util.EnumHandSide.RIGHT; break;
            case "showSubtitles": o.showSubtitles = yes; break;
            case "forceUnicodeFont":
                o.forceUnicodeFont = yes;
                mc.fontRenderer.setUnicodeFlag(mc.isUnicode());
                resize = true;
                break;
            case "lang":
                if (!value.equals(o.language)) {
                    net.minecraft.client.resources.Language language = mc.getLanguageManager().getLanguage(value);
                    if (language != null) {
                        o.language = value;
                        mc.getLanguageManager().setCurrentLanguage(language);
                        reload = true;
                        resize = true;
                    }
                }
                break;
            case "simulationDistance": return;
            default:
                if (key.startsWith("soundCategory_")) {
                    net.minecraft.util.SoundCategory cat = net.minecraft.util.SoundCategory.getByName(key.substring(14));
                    if (cat != null) o.setSoundLevel(cat, f);
                    return;
                }
                if (key.startsWith("modelPart_")) {
                    for (net.minecraft.entity.player.EnumPlayerModelParts part : net.minecraft.entity.player.EnumPlayerModelParts.values())
                        if (key.equals("modelPart_" + part.getPartName())) o.setModelPartEnabled(part, yes);
                    return;
                }
                if (HardwareDefaults.SCALE_KEY.equals(key) && !yes && !"false".equals(value)) {
                    if (!"off".equals(value)) Config.edit(HardwareDefaults.SCALE_MODE_KEY, value);
                    value = "off".equals(value) ? "false" : "true";
                }
                if (Tint.KEY.equals(key)) Tint.saved(value);
                if (key.equals("biomeBlendRadius") || key.equals(HardwareDefaults.LEAF_KEY)
                        || key.equals("terrain.occlusion") || key.equals("terrain.farTerrainMode"))
                    rebuild |= !value.equals(Config.text(key, normal(key)));
                if (key.equals("resolution")) fullscreenMode = true;
                boolean stars = "cosmetics.tabStar".equals(key) && Feature.TAB_STAR.on() != yes;
                Config.edit(key, value);
                if (stars) rip.antimatter.capes.TabStars.switched();
                if ("terrain.distantLand".equals(key) && !yes) rip.antimatter.land.Land.stop();
        }
    }

    static void synchronize(Nav nav) {
        snapshot().forEach(nav.opts::sync);
        for (String key : nav.saved.stringPropertyNames()) nav.saved.setProperty(key, Config.text(key, nav.saved.getProperty(key)));
        nav.saved.setProperty(Goal.KEY, Goals.selected());
        nav.saved.setProperty(Goal.LOCKS_KEY, Goals.locks());
        nav.resetGoal();
    }

    static void apply(Nav nav, boolean early) {
        Map<String, String> nativeEdits = nav.opts.changes();
        Map<String, String> video = new LinkedHashMap<>(nav.videoEdits);
        if (nativeEdits.isEmpty() && video.isEmpty()) return;
        nav.opts.changed.clear();
        nav.videoEdits.clear();
        String goal = video.remove(Goal.KEY);
        String first = video.remove(Goal.FROM_KEY);
        video.remove(Goal.AFTER_KEY);
        String shut = video.remove(Goal.LOCK_KEY), open = video.remove(Goal.UNLOCK_KEY);
        if (first != null) Goals.choose(first);
        if (goal != null && (first == null || !goal.equals(Goal.CUSTOM))) Goals.choose(goal);
        if (!Goals.graphics() && (!video.isEmpty() || nativeEdits.keySet().stream().anyMatch(VideoPages::has))) Goals.manual();
        nativeEdits.forEach(GameOptions::set);
        for (Map.Entry<String, String> edit : video.entrySet()) {
            String key = edit.getKey(), value = edit.getValue();
            set(key, value);
            nav.saved.setProperty(key, value);
        }
        Goals.check();
        if (shut != null) for (String key : shut.split(",")) Goals.lock(key, true);
        if (open != null) for (String key : open.split(",")) Goals.lock(key, false);
        if (goal != null || first != null) {
            for (String key : Goal.OWNED) {
                String value = Config.text(key, "");
                if (value.isEmpty()) nav.saved.remove(key);
                else nav.saved.setProperty(key, value);
            }
        }
        synchronize(nav);
        if (early) flush();
    }

    static boolean resize() {
        boolean result = resize;
        resize = false;
        return result;
    }

    static void flush() {
        Config.flush();
        if (!changed) return;
        changed = false;
        Minecraft mc = Minecraft.getMinecraft();
        if (fullscreenMode && mc.isFullScreen()) {
            mc.toggleFullscreen();
            mc.toggleFullscreen();
        }
        fullscreenMode = false;
        if (reload) {
            reload = false;
            mc.scheduleResourcesRefresh();
        }
        if (rebuild && mc.world != null && mc.renderGlobal != null) mc.renderGlobal.loadRenderers();
        rebuild = false;
        mc.gameSettings.saveOptions();
    }
}
