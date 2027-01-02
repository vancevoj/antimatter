package rip.antimatter.early;

import rip.antimatter.core.Config;
import java.util.*;
import org.lwjgl.opengl.Display;
import org.lwjgl.opengl.GL11;

/** Only a preset may adjust quality. One manual change gives the settings back to the player, and with Best Graphics only this one setting. */
public final class Goals {
    private static Presets presets;
    private static DeviceTable row;

    static void load() {
        if (presets != null) return;
        long heap = Runtime.getRuntime().maxMemory();
        long ram = HardwareDefaults.totalRam();
        row = DeviceTable.of(HardwareDefaults.previewKind(), GL11.glGetString(GL11.GL_VENDOR),
                GL11.glGetString(GL11.GL_RENDERER), -1, Runtime.getRuntime().availableProcessors(), ram, heap);
        String old = Config.text("video.1.7.10.preset", "");
        String fallback = old.equals("fast") ? Goal.FPS : old.equals("quality") ? Goal.GRAPHICS
                : old.equals("default") ? Goal.DEFAULT : Goal.CUSTOM;
        presets = new Presets(Config.text(Goal.KEY, fallback), size(Config.text(Goal.VALUES_KEY, "")), size(Config.text(Goal.OWN_KEY, "")), Config.text(Goal.LOCKS_KEY, ""));
        presets.start(owned());
        if (Config.fresh()) choose(Goal.DEFAULT);
        else check();
    }

    /** Before there were locks the size of the picture was two values. */
    private static String size(String saved) {
        Map<String, String> m = Goal.values(saved);
        String mode = m.remove(HardwareDefaults.SCALE_MODE_KEY);
        if (mode != null) m.put(HardwareDefaults.SCALE_KEY, "true".equals(m.get(HardwareDefaults.SCALE_KEY)) ? mode : "off");
        return Goal.text(m);
    }

    // ---- locks: what Best Graphics leaves as the player has set it

    static boolean locked(String key) { return presets != null && presets.locked(key); }

    static String locks() { load(); return Goal.text(presets.locks()); }

    static void lock(String key, boolean on) {
        load();
        if (on) {
            String value = owned().get(key);
            presets.lock(key, value == null ? Config.text(key, "") : value);
        } else if (!presets.unlock(key)) return;
        Reaching.relocked();
        save();
    }

    /** In the words of the ladder. */
    static Map<String, String> steps(Map<String, String> from) {
        Map<String, String> out = new LinkedHashMap<>(from);
        out.computeIfPresent("graphicsMode", (k, v) -> v.equals("0") ? "FAST" : "FANCY");
        out.computeIfPresent("renderClouds", (k, v) -> v.equals("true") ? "FANCY" : v.equals("false") ? "OFF" : "FAST");
        out.computeIfPresent("particles", (k, v) -> v.equals("0") ? "ALL" : "DECREASED");
        return out;
    }

    public static DeviceTable table() { load(); return row; }
    public static String selected() { load(); return presets.lit(false); }
    static boolean graphics() { return presets != null && Goal.GRAPHICS.equals(presets.goal()); }

    /** The goal of Best Graphics: the monitor's, or the player's own Max Framerate. */
    public static int hz() {
        if (graphics() && presets.locked(Goal.LIMIT)) {
            int own = (int) NavOptions.d(presets.locks().get(Goal.LIMIT));
            if (own >= FpsCap.LEAST && own != FpsCap.UNLIMITED) return own;
        }
        int rate = (Display.isFullscreen() ? Display.getDisplayMode() : Display.getDesktopDisplayMode()).getFrequency();
        return rate >= 24 && rate <= 1000 ? rate : 60;
    }

    static double pixels() { return (double) Display.getWidth() * Display.getHeight(); }

    static Map<String, String> owned() {
        Map<String, String> live = GameOptions.snapshot(), own = new LinkedHashMap<>();
        for (String key : Goal.OWNED) {
            if ("simulationDistance".equals(key) || "graphicsPreset".equals(key) || HardwareDefaults.SCALE_MODE_KEY.equals(key)) continue;
            if (live.containsKey(key)) own.put(key, live.get(key));
            else {
                String normal = HardwareDefaults.FAST_KEY.equals(key) || HardwareDefaults.SHADOW_KEY.equals(key)
                        ? "auto" : "true";
                String value = Config.text(key, normal);
                if (HardwareDefaults.SCALE_KEY.equals(key)) value = "true".equals(value) ? Config.text(HardwareDefaults.SCALE_MODE_KEY, "auto") : "off";
                own.put(key, value);
            }
        }
        return own;
    }

    static void check() {
        if (presets == null) return;
        Map<String, String> now = owned();
        boolean kept = !presets.kept(now).isEmpty();
        if (kept) Reaching.relocked();
        if (presets.changed(now) != null || kept) save();
    }

    static void manual() {
        load();
        if (graphics()) check(); // there a setting of the player's is locked, and everything else goes on
        else if (!Goal.CUSTOM.equals(presets.goal())) {
            Reaching.forget();
            presets.stop();
            save();
        }
    }

    static void choose(String goal) {
        load();
        Reaching.forget();
        if (Goal.CUSTOM.equals(goal)) {
            presets.custom(false).forEach(GameOptions::set);
            save();
            return;
        }
        presets.leave(owned(), false);
        if (Goal.GRAPHICS.equals(goal)) {
            Ladder ladder = ladder();
            ladder.values(first(ladder)).forEach(GameOptions::set);
        } else {
            boolean fast = Goal.FPS.equals(goal);
            DeviceTable use = fast ? row : DeviceTable.plain(row, HardwareDefaults.totalRam(), Runtime.getRuntime().maxMemory());
            if (use != null) {
                GameOptions.set("renderDistance", String.valueOf(use.renderDistance()));
                GameOptions.set("graphicsMode", String.valueOf(use.graphics()));
                GameOptions.set("renderClouds", use.clouds() == 2 ? "true" : use.clouds() == 1 ? "fast" : "false");
                GameOptions.set("entityDistanceScaling", String.valueOf(use.entityDistance() / 100.0));
                GameOptions.set("biomeBlendRadius", String.valueOf(use.biomeBlend()));
                GameOptions.set("particles", String.valueOf(use.particles()));
                GameOptions.set("mipmapLevels", String.valueOf(use.mipmapLevels()));
            }
            if (!fast) Goal.plain().forEach(GameOptions::set);
            else {
                GameOptions.set(HardwareDefaults.SCALE_KEY, "auto");
                GameOptions.set(HardwareDefaults.FAST_KEY, "auto");
                GameOptions.set(HardwareDefaults.SHADOW_KEY, "auto");
                GameOptions.set(HardwareDefaults.SHADOW_REUSE_KEY, "true");
                GameOptions.set(HardwareDefaults.LEAF_KEY, "true");
                GameOptions.set(HardwareDefaults.FOG_KEY, "true");
            }
            GameOptions.set("maxFps", String.valueOf(DeviceTable.framerateLimit()));
            GameOptions.set("enableVsync", String.valueOf(DeviceTable.vsync()));
        }
        presets.took(goal, owned());
        save();
    }

    static Ladder ladder() {
        return new Ladder(row, false, rip.antimatter.shading.Shaders.enabled() != null,
                GameOptions.flag("terrain.distantLand", false), Runtime.getRuntime().maxMemory()).keep(steps(presets.locks()));
    }

    static int[] first(Ladder ladder) {
        return ladder.first(Ladder.guess(row == null ? DeviceTable.Tier.UNKNOWN : row.tier(),
                (long) pixels(), rip.antimatter.shading.Shaders.enabled() != null), 1000.0 / hz());
    }

    static void adjusted() {
        if (!graphics()) return;
        presets.took(Goal.GRAPHICS, owned());
        save();
    }

    static void save() {
        Config.edit(Goal.KEY, presets.goal());
        Config.edit(Goal.VALUES_KEY, presets.values());
        Config.edit(Goal.OWN_KEY, presets.own());
        Config.edit(Goal.LOCKS_KEY, Goal.text(presets.locks()));
    }
}
