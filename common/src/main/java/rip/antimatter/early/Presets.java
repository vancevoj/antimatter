package rip.antimatter.early;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Which of the presets counts: Performance, Default, Best Graphics, or the player's own settings. A preset owns the settings it has set. As soon as one of them
 * has another value, and it was not the preset itself that changed it, all of them are the player's own and nothing adjusts itself any more.
 * Best Graphics is different: there a setting the player changes is locked. It stays as it is, and everything else goes on adjusting itself around it.
 */
public final class Presets {
    private String goal = Goal.NONE;
    private Map<String, String> ours = new LinkedHashMap<>(), own = new LinkedHashMap<>();
    /** What the player has locked for Best Graphics. It is kept while another preset is on. */
    private final Map<String, String> locks = new LinkedHashMap<>();

    /** As it was saved. */
    public Presets(String goal, String values, String own, String locks) {
        this.goal = goal;
        ours.putAll(Goal.values(values));
        this.own.putAll(Goal.values(own));
        this.locks.putAll(Goal.values(locks));
    }

    public Map<String, String> locks() {
        return java.util.Collections.unmodifiableMap(locks);
    }

    public boolean locked(String key) {
        return locks.containsKey(key);
    }

    /** This setting stays at this value. */
    public void lock(String key, String value) {
        locks.put(key, value);
        if (goal.equals(Goal.GRAPHICS) && ours.containsKey(key)) ours.put(key, value);
    }

    /** Best Graphics may adjust it again. True if it was locked. */
    public boolean unlock(String key) {
        return locks.remove(key) != null;
    }

    /** What the player has changed while Best Graphics is on: locked from now on, each at its new value. Gives the names. */
    public java.util.List<String> kept(Map<String, String> now) {
        if (!goal.equals(Goal.GRAPHICS)) return Old.list();
        java.util.List<String> out = new java.util.ArrayList<>();
        now.forEach((k, v) -> {
            if (!Goal.lockable(k)) return;
            String was = ours.putIfAbsent(k, v);   // on the title screen nothing was set yet, and some of it never is here: from now on a change is seen
            if (was == null || was.equals(v)) return;
            lock(k, v);
            out.add(k);
        });
        return out;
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
        Map<String, String> back = lit(defaults).equals(Goal.CUSTOM) ? java.util.Collections.emptyMap() : own;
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
        for (Map.Entry<String, String> e : ours.entrySet()) {
            String v = now.get(e.getKey());
            if (v == null || v.equals(e.getValue()) || goal.equals(Goal.GRAPHICS) && Goal.lockable(e.getKey())) continue;   // there it is locked (kept)
            stop();
            return e.getKey();
        }
        return null;
    }

    /** The game starts. What Best Graphics changed last may be saved in one file and not in the other: what is there now counts. */
    public void start(Map<String, String> now) {
        if (!goal.equals(Goal.GRAPHICS)) return;
        ours.replaceAll((k, v) -> now.getOrDefault(k, v));
        locks.replaceAll((k, v) -> now.getOrDefault(k, v));
    }
}
