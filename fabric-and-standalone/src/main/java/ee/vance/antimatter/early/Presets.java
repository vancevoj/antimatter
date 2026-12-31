package ee.vance.antimatter.early;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Which of the presets counts: Performance, Default, Best Graphics, or the player's own settings. A preset owns the settings it has set. As soon as one of them
 * has another value, and it was not the preset itself that changed it, all of them are the player's own and nothing adjusts itself any more.
 */
public final class Presets {
    private String goal = Goal.NONE;
    private Map<String, String> ours = new LinkedHashMap<>(), own = new LinkedHashMap<>();

    /** As it was saved. */
    public Presets(String goal, String values, String own) {
        this.goal = goal;
        ours.putAll(Goal.values(values));
        this.own.putAll(Goal.values(own));
    }

    /** What is saved: the preset, the values it has set, and the player's own from before it. */
    public String goal() {
        return goal;
    }

    public String values() {
        return Goal.text(ours);
    }

    public String own() {
        return Goal.text(own);
    }

    public static boolean preset(String goal) {
        return goal.equals(Goal.FPS) || goal.equals(Goal.DEFAULT) || goal.equals(Goal.GRAPHICS);
    }

    /** The button that is lit. Nobody has chosen anything yet: settings that are exactly what a first start gives are Default, all others the player's own. */
    public String lit(boolean defaults) {
        return preset(goal) || goal.equals(Goal.CUSTOM) ? goal : defaults ? Goal.DEFAULT : Goal.CUSTOM;
    }

    /** Before a preset sets anything: the player's own settings are kept for the way back. */
    public void leave(Map<String, String> now, boolean defaults) {
        if (lit(defaults).equals(Goal.CUSTOM)) own = new LinkedHashMap<>(now);
    }

    /** A preset was chosen and has set these values. */
    public void took(String preset, Map<String, String> values) {
        goal = preset;
        ours = new LinkedHashMap<>(values);
    }

    /** The preset itself changes something while it is on. */
    public void adjusted(String key, String value) {
        if (preset(goal)) ours.put(key, value);
    }

    /** A click on Custom. What has to be set for it: the player's own settings, or nothing when there never were any or they are there already. */
    public Map<String, String> custom(boolean defaults) {
        Map<String, String> back = lit(defaults).equals(Goal.CUSTOM) ? Map.of() : own;
        stop();
        return back;
    }

    /** Everything stays as it is now. */
    public void stop() {
        goal = Goal.CUSTOM;
        ours = new LinkedHashMap<>();
    }

    /** Whether the player has changed a setting of the preset: then all of them are the player's from now on. Gives the setting, or null. */
    public String changed(Map<String, String> now) {
        if (!preset(goal)) return null;
        for (var e : ours.entrySet()) {
            String v = now.get(e.getKey());
            if (v == null || v.equals(e.getValue())) continue;
            stop();
            return e.getKey();
        }
        return null;
    }

    /** The game starts. What Best Graphics changed last may be saved in one file and not in the other: what is there now counts. */
    public void start(Map<String, String> now) {
        if (goal.equals(Goal.GRAPHICS)) ours.replaceAll((k, v) -> now.getOrDefault(k, v));
    }
}
