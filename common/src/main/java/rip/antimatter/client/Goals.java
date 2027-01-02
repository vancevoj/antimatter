package rip.antimatter.client;

import rip.antimatter.api.PackLevels;
import rip.antimatter.core.Config;
import rip.antimatter.core.Feature;
import rip.antimatter.core.Live;
import rip.antimatter.core.Log;
import rip.antimatter.early.Goal;
import rip.antimatter.early.HardwareDefaults;
import rip.antimatter.early.Ladder;
import rip.antimatter.early.Presets;
import rip.antimatter.land.LandWish;
import rip.antimatter.machine.Machine;
import net.minecraft.client.Minecraft;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The presets of Video Settings at work: {@link Presets} knows which one counts, this class reads and sets the settings. */
public final class Goals {
    private static Presets presets;
    private static boolean started;

    static {
        PackLevels.answer(new PackLevels.Locks() {
            @Override
            public boolean there() {
                return graphics() && !Config.safeMode();
            }

            @Override
            public boolean locked(String pack) {
                return Goals.locked(Goal.PACK + pack);
            }

            @Override
            public void lock(String pack, boolean on) {
                Goals.lock(Minecraft.getInstance(), Goal.PACK + pack, on);
            }
        });
    }

    private Goals() {
    }

    private static Presets presets() {
        if (presets == null) presets = new Presets(Config.videoGoal, Config.videoGoalValues, Config.videoGoalOwn, Config.videoGoalLocks);
        return presets;
    }

    /** The preset whose button is lit. */
    public static String chosen(Minecraft mc) {
        return presets().lit(standard(mc, Goal.DEFAULT));
    }

    static boolean graphics() {
        return presets().goal().equals(Goal.GRAPHICS);
    }

    // ---- locks: what Best Graphics leaves as the player has set it

    /** What was locked in the early menu: each at the value it has as soon as everything from there is set. */
    private static final Set<String> waiting = new java.util.LinkedHashSet<>();

    /** The settings that show a lock now: what Best Graphics sets on this computer, and of Distant Land what the player has chosen. Empty while it is not on. */
    public static Set<String> lockable(Minecraft mc) {
        if (!graphics() || Config.safeMode()) return Set.of();
        Set<String> out = new HashSet<>();
        for (String k : ladder(mc).keys()) if (Goal.lockable(k)) out.add(k);
        if (Config.fileValue(Feature.DISTANT_LAND)) out.addAll(landNow().keySet());
        return out;
    }

    public static boolean locked(String key) {
        return graphics() && presets().locked(key);
    }

    /** How many settings are locked. */
    public static int locks() {
        return presets().locks().size();
    }

    /** A click on a lock. The value it has now stays, or Best Graphics may adjust it again: at once where it always sets the same, with all others as soon as the settings are closed. */
    public static void lock(Minecraft mc, String key, boolean on) {
        if (!graphics()) return;
        Map<String, String> before = now(mc);
        if (on) {
            String v = Goal.land(key) ? landAs(key) : before.get(key);
            if (v == null) return;
            presets().lock(key, v);
        } else if (presets().unlock(key)) free(mc, key);
        kept(mc, before, (on ? "locked " : "unlocked ") + key);
    }

    public static void unlockAll(Minecraft mc) {
        Map<String, String> before = now(mc);
        for (String k : List.copyOf(presets().locks().keySet())) {
            presets().unlock(k);
            free(mc, k);
        }
        kept(mc, before, "nothing locked");
    }

    private static void free(Minecraft mc, String key) {
        String fixed = ladder(mc).fixed.get(key);
        var value = VideoValues.all(mc).get(key);
        if (fixed == null || value == null) return;
        value.set().accept(fixed);
        adjusted(Map.of(key, value.get().get()));
    }

    private static void kept(Minecraft mc, Map<String, String> before, String what) {
        save();
        VideoValues.settle(mc, before);
        Reaching.again();
        Log.info("Best Graphics: " + what + (locks() == 0 ? "" : "; locked are " + Goal.text(presets().locks())));
    }

    /** What the player has chosen for Distant Land. It is no setting of a preset, only Best Graphics may take some of it back. */
    private static Map<String, String> landNow() {
        return Map.of(Goal.LAND_DISTANCE, Integer.toString(Config.landDistance), Goal.LAND_DETAIL, Config.landDetail);
    }

    private static Map<String, String> land;

    /** How far or how fine it is now, as a choice: what it has found by itself counts as chosen from here on. Null while there is no land to ask. */
    private static String landAs(String key) {
        String v = landNow().get(key);
        if (!Goal.auto(v)) return v;
        if (!rip.antimatter.land.Land.showing()) return null;
        if (key.equals(Goal.LAND_DISTANCE)) Config.set(key, v = Integer.toString(Config.landDistance = LandWish.DISTANCES.get(LandWish.index(LandWish.now()))));
        else Config.set(key, v = Config.landDetail = LandWish.detail());
        land = landNow();
        return v;
    }

    /** A setting was changed while Best Graphics is on: it is locked at its new value, and the preset goes on with all others. */
    private static void keep(Minecraft mc, Map<String, String> now) {
        Set<String> kept = new java.util.LinkedHashSet<>(presets().kept(now));
        for (String k : waiting) {
            String v = Goal.land(k) ? landNow().get(k) : now.get(k);
            if (v != null && !(Goal.land(k) && Goal.auto(v))) {
                presets().lock(k, v);
                kept.add(k);
            }
        }
        waiting.clear();
        Map<String, String> is = landNow();
        if (land != null && !is.equals(land)) is.forEach((k, v) -> {
            if (v.equals(land.get(k))) return;
            if (Goal.auto(v)) presets().unlock(k);
            else presets().lock(k, v);
            kept.add(k);
        });
        if (kept.isEmpty()) return;
        save();
        Reaching.again();
        Log.info("Best Graphics: " + String.join(", ", kept) + " changed; locked are " + Goal.text(presets().locks()));
    }

    /** Before there were locks, a limit for Best Graphics had a key of its own, and a distance chosen for Distant Land was never taken back. */
    private static void olderLocks() {
        String limit = Config.fileText(Goal.LIMIT_KEY);
        if (limit != null && !limit.isBlank() && !limit.equals(Goal.UNLIMITED)) {
            if (!presets().locked(Goal.LIMIT)) presets().lock(Goal.LIMIT, limit.strip());
            Config.set(Goal.LIMIT_KEY, Goal.UNLIMITED);
            save();
        }
        String locks = Config.fileText(Goal.LOCKS_KEY);   // "none" once there were locks
        if ((locks == null || locks.isBlank()) && graphics() && Config.landDistance > 0) {
            presets().lock(Goal.LAND_DISTANCE, Integer.toString(Config.landDistance));
            save();
        }
    }

    /** Best Graphics itself has set something. */
    static void adjusted(Map<String, String> values) {
        values.forEach(presets()::adjusted);
        Config.videoGoalValues = presets().values();
    }

    static Map<String, String> now(Minecraft mc) {
        Map<String, String> out = new LinkedHashMap<>();
        VideoValues.all(mc).forEach((k, v) -> out.put(k, v.get().get()));
        return out;
    }

    /** Settings Performance returns to Auto that have no place in {@link VideoValues}. */
    private static Map<String, String> autos() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put(HardwareDefaults.SHARPEN_KEY, Config.sharpenMode);
        m.put(HardwareDefaults.FAR_TERRAIN_MODE_KEY, Config.fileValue(Feature.FAR_TERRAIN) ? Config.farTerrainMode : "full");
        return m;
    }

    /** All that a click on Performance or Default changes, for the way back: also the capes. Distant Land is a matter of its own, no preset touches it. */
    private static Map<String, String> all(Minecraft mc) {
        Map<String, String> m = now(mc);
        m.putAll(autos());
        m.put(Feature.CAPE_PHYSICS.id, String.valueOf(Config.fileValue(Feature.CAPE_PHYSICS)));
        for (Feature f : rip.antimatter.plain.LeftOut.here()) if (HardwareDefaults.KEYS.contains(f.id)) m.put(f.id, String.valueOf(Config.fileValue(f)));
        return m;
    }

    /** Whether everything is as this preset sets it on this computer, also the quality of our own packs. */
    private static boolean standard(Minecraft mc, String goal) {
        if (!DeviceSettings.as(mc, goal)) return false;
        Map<String, String> now = now(mc);
        for (var e : looks(goal).entrySet()) if (now.containsKey(e.getKey()) && !e.getValue().equals(now.get(e.getKey()))) return false;
        var packs = PackLevels.source();
        if (packs != null) for (var e : packs.chosen().entrySet()) if (!e.getValue().equals(packs.standard(e.getKey()))) return false;
        return true;
    }

    /** Antimatter's own settings that change the picture, as this preset wants them. What is hidden stays out in both. */
    private static Map<String, String> looks(String goal) {
        Map<String, String> m = new LinkedHashMap<>();
        if (goal.equals(Goal.DEFAULT)) m.putAll(Goal.plain());
        else {
            m.put(HardwareDefaults.SHADOW_REUSE_KEY, "true");
            m.put(HardwareDefaults.SURFACE_KEY, "true");
        }
        m.put(HardwareDefaults.LEAF_KEY, "true");
        m.put(HardwareDefaults.FOG_KEY, "true");
        m.put(HardwareDefaults.SMOOTH_KEY, String.valueOf(smooth(goal)));
        return m;
    }

    /** Smooth edges belong to the picture of Default and Best Graphics, where a graphics card of its own has the time for them. Performance takes what is fastest. */
    private static boolean smooth(String goal) {
        return !goal.equals(Goal.FPS) && switch (DeviceSettings.tier()) {
            case DISCRETE_HIGH, DISCRETE -> true;
            default -> false;
        };
    }

    /** Sets them, all but those the player has just chosen in the early menu. */
    static void look(Minecraft mc, String goal, Set<String> keep) {
        var values = VideoValues.all(mc);
        looks(goal).forEach((k, v) -> {
            if (!keep.contains(k) && values.containsKey(k) && !values.get(k).get().get().equals(v)) values.get(k).set().accept(v);
        });
        if (goal.equals(Goal.DEFAULT) && !keep.contains(HardwareDefaults.FAR_TERRAIN_MODE_KEY) && !keep.contains(Feature.FAR_TERRAIN.id)) StartupVideo.apply(Map.of(HardwareDefaults.FAR_TERRAIN_MODE_KEY, "full"));
    }

    /** One click. */
    public static void choose(Minecraft mc, String goal) {
        boolean defaults = standard(mc, Goal.DEFAULT);
        if (goal.equals(Goal.CUSTOM)) {
            Map<String, String> back = presets().custom(defaults);
            save();
            if (!back.isEmpty()) set(mc, back);
        } else {
            Map<String, String> before = now(mc);
            presets().leave(all(mc), defaults);
            if (goal.equals(Goal.GRAPHICS)) {
                presets().took(goal, Map.of());
                // The limit first: it says what is aimed at.
                var values = VideoValues.all(mc);
                values.get(Goal.LIMIT).set().accept(presets().locks().getOrDefault(Goal.LIMIT, Goal.UNLIMITED));
                presets().locks().forEach((k, v) -> {
                    if (values.containsKey(k) && !values.get(k).get().get().equals(v)) values.get(k).set().accept(v);
                });
                Reaching.chosen(mc);
                VideoValues.settle(mc, before);
            } else {
                DeviceSettings.apply(mc, goal);
                var packs = PackLevels.source();
                if (packs != null) for (String p : packs.chosen().keySet()) packs.choose(p, packs.standard(p));
                took(mc, goal);
            }
            save();
        }
        if (!graphics()) Reaching.forget();
        Log.info("Video Settings: " + Goal.name(goal) + "; " + Goal.text(now(mc)));
    }

    private static void took(Minecraft mc, String goal) {
        Map<String, String> values = now(mc);
        values.putAll(autos());
        presets().took(goal, values);
    }

    /** The player's own settings again, those that differ. */
    private static void set(Minecraft mc, Map<String, String> back) {
        Map<String, String> was = now(mc), is = all(mc), rest = new LinkedHashMap<>();
        var values = VideoValues.all(mc);
        back.forEach((k, v) -> {
            if (v.equals(is.get(k)) || !is.containsKey(k)) return;
            if (values.containsKey(k)) values.get(k).set().accept(v);
            else rest.put(k, v);
        });
        String capes = rest.remove(Feature.CAPE_PHYSICS.id);
        if (capes != null) rip.antimatter.core.Live.choose(List.of(Feature.CAPE_PHYSICS), Boolean.parseBoolean(capes));
        StartupVideo.apply(rest);
        VideoValues.settle(mc, was);
    }

    /** What was changed in the menus from before the game was there, and still has to be set. */
    public record Edits(Map<String, String> video, Map<String, String> options) {
    }

    /** A preset chosen there comes first. Of its settings only those stay that were changed after it, and then they are the player's own. */
    public static Edits early(Map<String, String> video, Map<String, String> options) {
        Minecraft mc = Minecraft.getInstance();
        String goal = video.get(Goal.KEY), from = video.get(Goal.FROM_KEY);
        List<String> keys = names(video.get(Goal.LOCK_KEY)), freed = names(video.get(Goal.UNLOCK_KEY));
        freed.forEach(presets()::unlock);
        waiting.addAll(keys);
        if (keys.contains(HardwareDefaults.SCALE_KEY)) {
            keys = new java.util.ArrayList<>(keys);
            keys.add(HardwareDefaults.SCALE_MODE_KEY);
        }
        if (!keys.isEmpty() || !freed.isEmpty()) {
            video = new LinkedHashMap<>(video);
            video.keySet().removeAll(List.of(Goal.LOCK_KEY, Goal.UNLOCK_KEY));
            save();
        }
        if (goal == null) return new Edits(video, options);
        Set<String> after = new HashSet<>(keys);
        if (from != null) {
            after.addAll(List.of(video.getOrDefault(Goal.AFTER_KEY, "").split(",")));
            if (!from.equals(presets().goal())) choose(mc, from);
            presets().stop();
            save();
        } else choose(mc, goal);
        if (goal.equals(Goal.CUSTOM) && from == null) return new Edits(video, options);
        return new Edits(left(video, after), left(options, after));
    }

    private static List<String> names(String list) {
        return list == null || list.isBlank() ? List.of() : List.of(list.split(","));
    }

    private static Map<String, String> left(Map<String, String> edits, Set<String> after) {
        Map<String, String> out = new LinkedHashMap<>(edits);
        out.keySet().removeIf(k -> Goal.OWNED.contains(k) && !after.contains(k));
        return out;
    }

    /** The first start has set this computer's defaults, all but what the player had already changed in the early menu. */
    static void defaults(Minecraft mc, String goal, Set<String> kept) {
        took(mc, goal);
        if (kept.stream().anyMatch(Goal.OWNED::contains) && !standard(mc, goal)) presets().stop();
        save();
    }

    static void save() {
        Config.videoGoal = presets().goal();
        Config.videoGoalValues = presets().values();
        Config.videoGoalOwn = presets().own();
        Config.videoGoalLocks = presets().locks().isEmpty() ? "none" : Goal.text(presets().locks());
        Config.set(Goal.KEY, Config.videoGoal);
        Config.set(Goal.VALUES_KEY, Config.videoGoalValues);
        Config.set(Goal.OWN_KEY, Config.videoGoalOwn);
        Config.set(Goal.LOCKS_KEY, Config.videoGoalLocks);
    }

    /** Once a tick. A setting of the preset that the player has changed: from now on all of them are the player's own, or this one is locked (Best Graphics). */
    public static void tick(Minecraft mc) {
        // From before there were presets, with everything as Antimatter had set it: that is Performance now.
        if (!started && presets().goal().equals(Goal.NONE) && "done".equals(Config.firstBoot) && !Config.safeMode() && Machine.ready() && standard(mc, Goal.FPS)) {
            took(mc, Goal.FPS);
            save();
        }
        // From before there was this setting: a preset has it as it is meant to be from now on, and somebody's own settings stay as they are.
        if (!started && Presets.preset(presets().goal()) && Config.unset(Feature.ANTI_ALIAS) && !Config.safeMode()) {
            if (!Machine.ready()) return;
            Live.choose(List.of(Feature.ANTI_ALIAS), smooth(presets().goal()));
        }
        if (Presets.preset(presets().goal()) && !Config.safeMode()) {
            Map<String, String> now = now(mc);
            now.putAll(autos());
            if (!started) {
                olderLocks();
                presets().start(now);
            }
            if (graphics()) keep(mc, now);
            String key = presets().changed(now);
            if (key != null) {
                save();
                Reaching.forget();
                Log.info("Video Settings: Custom, because " + key + " was changed to " + now.get(key));
            }
        }
        land = landNow();
        started = true;
        Reaching.tick(mc);
    }

    /** What may be raised on this computer now. */
    static Ladder ladder(Minecraft mc) {
        boolean pack = Reaching.pack();
        return new Ladder(DeviceSettings.table(), VideoValues.MODERN, pack, Config.fileValue(Feature.DISTANT_LAND), Machine.MAX_HEAP, pack ? Reaching.ours() : null).keep(presets().locks());
    }
}
