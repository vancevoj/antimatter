package rip.antimatter.early;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.imageio.ImageIO;

/** Only the client's own pictures and language files, even before its texture manager exists. */
final class VanillaTitle {
    private static final Map<String, String> english = readEnglish();
    private final Map<String, String> labels = new HashMap<>();
    private final Map<String, String> locales = new TreeMap<>();
    final Map<String, Img> images = new HashMap<>();
    private String current;
    boolean live;
    String splash;

    /** Only the first title uses this choice. Its replacement keeps the same words. */
    String splash() {
        if (splash != null) return splash;
        java.time.LocalDate now = java.time.LocalDate.now();
        int date = now.getMonthValue() * 100 + now.getDayOfMonth();
        if (date == 1109) return splash = "Happy birthday, ez!";
        if (date == 601) return splash = "Happy birthday, Notch!";
        if (date == 101) return splash = "Happy new year!";
        if (date == 1224) return splash = "Merry X-mas!";
        if (date == 1031) return splash = "OOoooOOOoooo! Spooky!";
        try (InputStream stream = VanillaTitle.class.getResourceAsStream("/assets/minecraft/texts/splashes.txt")) {
            if (stream != null) {
                BufferedReader lines = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
                List<String> choices = new ArrayList<>();
                for (String line; (line = lines.readLine()) != null;) {
                    line = line.trim();
                    if (!line.isEmpty() && line.hashCode() != 125780783 && line.chars().allMatch(c -> c >= 32 && c <= 126)) choices.add(line);
                }
                if (!choices.isEmpty()) return splash = choices.get(java.util.concurrent.ThreadLocalRandom.current().nextInt(choices.size()));
            }
        } catch (IOException ignored) {}
        return splash = "";
    }


    VanillaTitle() {
        locales.put("en_us", "English (US)");
        readLanguages();
        setLanguage("en_us");
    }

    static final class Img {
        final int width, height;
        final int[] pixels;
        Img(BufferedImage image) {
            width = image.getWidth();
            height = image.getHeight();
            pixels = image.getRGB(0, 0, width, height, null, 0, width);
        }
        int w() { return width; }
        int h() { return height; }
    }

    private static Map<String, String> readEnglish() {
        Map<String, String> entries = new HashMap<>();
        try (InputStream in = VanillaTitle.class.getResourceAsStream("/assets/antimatter/lang/en_us.json")) {
            if (in != null) {
                for (Map.Entry<String, JsonElement> entry : new JsonParser().parse(
                        new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject().entrySet())
                    entries.put(entry.getKey(), entry.getValue().getAsString());
            }
        } catch (IOException | RuntimeException ignored) {}
        return entries;
    }

    static String message(String key, Object... values) {
        return String.format(Locale.ROOT, english.getOrDefault(key, key), values);
    }

    static String setting(String id) {
        String name = english.get("antimatter.setting." + id);
        if (name != null) return name;
        String part = id.substring(id.lastIndexOf('.') + 1).replaceAll("([a-z])([A-Z])", "$1 $2").toLowerCase(Locale.ROOT);
        return Character.toUpperCase(part.charAt(0)) + part.substring(1);
    }

    static String help(String key) {
        return english.getOrDefault("antimatter.help." + key, english.get("antimatter.vanilla." + key));
    }

    void readLanguages() {
        try (InputStream in = VanillaTitle.class.getResourceAsStream("/pack.mcmeta")) {
            if (in == null) return;
            for (Map.Entry<String, JsonElement> entry : new JsonParser().parse(
                    new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonObject("language").entrySet()) {
                com.google.gson.JsonObject o = entry.getValue().getAsJsonObject();
                locales.put(entry.getKey(), o.get("name").getAsString() + " (" + o.get("region").getAsString() + ")");
            }
        } catch (IOException | RuntimeException ignored) {}
    }

    Map<String, String> languages() { return locales; }

    void setLanguage(String lang) {
        Say.language(lang);
        if (lang.equals(current)) return;
        current = lang;
        labels.clear();
        read("en_US");
        String[] extra = {
                "accessibility.onboarding.screen.title=Welcome to Minecraft!\n\nWould you like to enable the Narrator or visit the Accessibility Settings?",
                "accessibility.onboarding.accessibility.button=Accessibility Settings...",
                "options.narrator=Narrator", "options.narrator.notavailable=Not Available", "options.pixel_value=%s px",
                "selectWorld.commands=Cheats", "selectWorld.version=Version:", "multiplayer.status.cannot_connect=Can't connect to server",
                "multiplayer.status.pinging=Pinging...", "options.mipmapLevels=Mipmap Levels",
                "options.accessibility.title=Accessibility Settings", "options.online.title=Online Options",
                "options.realmsNotifications=Realms News & Invites", "options.mouse_settings.title=Mouse Settings",
                "options.chat.title=Chat Settings", "controls.keybinds=Key Binds...",
                "options.generic_value=%s: %s", "options.percent_value=%s: %s%%", "options.chunks=%s chunks",
                "options.framerate=%s fps", "options.framerateLimit.max=Unlimited", "options.framerateLimit=Max Framerate",
                "options.renderDistance=Render Distance", "options.videoTitle=Video Settings", "options.guiScale=GUI Scale",
                "options.vsync=VSync", "options.anaglyph=3D Anaglyph", "options.entityShadows=Entity Shadows", "options.showCape=Show Cape", "options.skinCustomisation.title=Skin Customization",
                "options.advancedOpengl=Advanced OpenGL", "options.anisotropicFiltering=Anisotropic Filtering",
                "options.ao.min=Minimum", "options.ao.max=Maximum", "options.gamma.default=Default",
                "options.fullscreen.resolution=Fullscreen Resolution", "options.fullscreen.current=Current",
                "options.biomeBlendRadius=Biome Blend", "options.entityDistanceScaling=Entity Distance",
                "options.glintStrength=Glint Strength", "options.glintSpeed=Glint Speed", "options.screenEffectScale=Distortion Effects",
                "options.fovEffectScale=FOV Effects", "options.accessibility.menu_background_blurriness=Menu Background Blur",
                "options.autosaveIndicator=Autosave Indicator", "options.prioritizeChunkUpdates=Chunk Builder", "options.prioritizeChunkUpdates.none=Threaded",
                "options.prioritizeChunkUpdates.byPlayer=Semi Blocking", "options.prioritizeChunkUpdates.nearby=Fully Blocking",
                "options.clouds.fast=Fast", "options.clouds.fancy=Fancy", "options.attack.crosshair=Crosshair", "options.attack.hotbar=Hotbar",
                "options.fov=FOV", "options.fov.min=Normal", "options.fov.max=Quake Pro", "options.guiScale.auto=Auto",
                "options.online=Online...", "options.accessibility=Accessibility Settings...", "options.mouse_settings=Mouse Settings...",
                "selectWorld.search=Search...", "options.telemetry=Antimatter...", "options.credits_and_attribution=Credits...",
                "gui.proceed=Proceed", "gui.continue=Continue", "gui.back=Back", "options.font=Font Settings...",
                "options.resourcepack=Resource Packs...", "options.chat=Chat Settings...", "options.title=Options",
                "options.sounds=Music & Sounds...", "options.skinCustomisation=Skin Customization...", "menu.disconnect=Disconnect"
        };
        for (String line : extra) labels.put(line.substring(0, line.indexOf('=')), line.substring(line.indexOf('=') + 1));
        String[] blend = {"Fastest", "Fast", "Normal", "High", "Very High", "Extreme", "Showoff", "Maximum"};
        for (int i = 1; i <= 15; i += 2) {
            String distance = i == 1 ? tr("options.off") : i + "x" + i;
            labels.put("options.biomeBlendRadius." + i, distance + " (" + blend[i / 2] + ")");
        }
        if (!lang.equalsIgnoreCase("en_us") && lang.matches("[a-zA-Z_]{2,16}")) read(lang);
        NavUi.switches(tr("options.on"), tr("options.off"));
    }

    private void read(String code) {
        try (InputStream in = VanillaTitle.class.getResourceAsStream("/assets/minecraft/lang/" + code + ".lang")) {
            if (in == null) return;
            BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            for (String s; (s = reader.readLine()) != null;) {
                int p = s.indexOf('=');
                if (p > 0 && !s.startsWith("#")) labels.put(s.substring(0, p), s.substring(p + 1));
            }
        } catch (IOException ignored) {}
    }

    String fmt(String key, Object... values) {
        String format = tr(key);
        try { return values.length == 0 ? format : String.format(Locale.ROOT, format, values); }
        catch (IllegalFormatException ignored) { return format; }
    }

    boolean has(String key) { return labels.containsKey(key) || english.containsKey(key); }
    String tr(String key) { return tr(key, key); }
    String tr(String key, String def) { return labels.getOrDefault(key, english.getOrDefault(key, def)); }

    static Img decodeImage(byte[] data) {
        try { return decode(new ByteArrayInputStream(data)); }
        catch (IOException | RuntimeException bad) { return null; }
    }

    private static Img decode(InputStream input) throws IOException {
        // Keep the first font and panorama reads off the temporary file path.
        BufferedImage image = ImageIO.read(new javax.imageio.stream.MemoryCacheImageInputStream(input));
        return image == null ? null : new Img(image);
    }

    Img image(String key) {
        if (images.containsKey(key)) return images.get(key);
        Img img = null;
        try (InputStream in = VanillaTitle.class.getResourceAsStream("/assets/minecraft/" + key)) {
            if (in != null) img = decode(in);
        } catch (IOException | RuntimeException ignored) {}
        images.put(key, img);
        return img;
    }
}
