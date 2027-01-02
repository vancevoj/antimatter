package rip.antimatter.core;

import rip.antimatter.early.HardwareDefaults;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * Plain properties file, readable before any game class loads (mixin plugin time).
 * Unknown or broken values fall back to defaults. The file keeps only what the player changed; defaults are written
 * as commented lines, so a new default in an update reaches everyone who did not touch that setting.
 *
 * <p>Tunables are declared in {@link #declare()}: one line each.
 */
public final class Config {
    public static final String FILE = "antimatter.properties";
    private static final String MARKER = "# antimatter config format 2";

    /** Only what the player changed. Defaults are never stored, so new defaults reach existing installs. */
    static final Properties FILE_VALUES = new Properties();
    /** Overrides for one session (-Dantimatter.set), never written. */
    private static final Properties OVERRIDES = new Properties();
    private static final Map<String, String> COMMENTS = new LinkedHashMap<>();
    private static final Map<String, String> DEFAULTS = new LinkedHashMap<>();

    /** Live defaults, bounds and choices shared by the file parser and the tuning menu. */
    public record Tuning(String key, String help, String initial, int min, int max, List<String> choices) {
        public boolean accepts(String value) {
            if (!choices.isEmpty()) {
                return choices.contains(value);
            }
            try {
                int n = Integer.parseInt(value);
                return n >= min && n <= max;
            } catch (NumberFormatException bad) {
                return false;
            }
        }
    }

    /** Switches whose default depends on the other mods: a choice of the player is always written down. */
    private static final java.util.Set<String> SOLO_KEYS = Solo.EXTRA.stream().map(f -> f.id).collect(java.util.stream.Collectors.toUnmodifiableSet());
    private static final Map<String, Tuning> TUNING = new LinkedHashMap<>();
    private static final Properties START_VALUES = new Properties();
    private static HardwareDefaults hardware = HardwareDefaults.STANDARD;
    private static boolean loaded;
    private static boolean safe;
    private static Path path;

    /** Frames allowed in flight on the GPU (1 = lowest latency, 2 = default, 0 = leave it to the driver). */
    public static int framesInFlight = 2;
    /** auto: resample only when the mouse is slower than the display; always; off. */
    public static String mouseMode = "auto";
    /** Boot: threads for the background part of the first load before the title screen is up (0 = half the cores). */
    public static int bootLateThreads = 0;
    /** Boot: resource pack changes on the menus also return early and finish in the background. */
    public static boolean bootSplitLater = true;
    /** Boot: game thread time per frame given to the background part of the first load, in ms. */
    public static int bootFrameBudgetMs = 8;
    /** Boot: game thread time per frame for the background load while a world or server join waits for it, in ms. */
    public static int bootJoinBudgetMs = 100;
    /** Live inventory background effect. The menu blur setting belongs to Minecraft. */
    public static final String INVENTORY_BLUR_KEY = "inventory.blur";
    public static int inventoryBlur;
    public static final String INVENTORY_DIMMING_KEY = "inventory.dimming";
    public static int inventoryDimming = 50;
    /** Legacy hud.fps=left/right remains usable. */
    public static String hudFps = "off";
    /** off, normal or scroll (client/Zoom). */
    public static String zoomMode = "off";
    public static boolean zoomCinematic = true;
    public static String hudCorner = "left";
    public static String hudSize = "normal";
    /** Distant land: chunks (0: automatic), auto/low/medium/high/ultra, auto/gentle/fast. */
    public static volatile int landDistance;
    /** How thick the fog over Distant Land is, in percent. */
    public static volatile int landFog = 100;
    public static volatile String landDetail = "auto", landSpeed = "auto", landNear = "auto";
    /** The look of Antimatter: on its own screens and Video Settings, and on all others. */
    public static volatile boolean themeSettings = true, themeGame;
    /** Antimatter's picture while the game loads, instead of Minecraft's. */
    public static volatile boolean loadingScreen = true;
    public static boolean showCapes;
    /** {@link rip.antimatter.bench.Words}: the page before the first report has been agreed to; which accounts have a cape already. */
    public static volatile boolean benchAgreed;
    public static volatile String capeOwners = "";
    /** Long-frame threshold for stall forensics, in ms (0 = automatic). */
    public static int stallThresholdMs = 0;
    /** After a GPU stall in a world (StallVerdict), the newest GPU paths step aside (GpuReset). */
    public static boolean stallStepAside = true;
    /** Replay: every cached block entity is re-rendered and compared about once per this many ms while visible. */
    public static int replayVerifyMs = 1000;
    /** Replay: block entities captured per frame while proving them static (each capture costs one extra render). */
    public static int replayCaptureBudget = 512;
    /** Replay: 1 = also batch opaque render types outside vanilla's fixed block entity sheets. */
    public static int replayAnyOpaque = 0; // 1 can draw over blended draws made mid-loop (beacon beam), see REVIEW.md
    /** Video memory the GUI icon atlas may use, in MB. */
    public static int guiAtlasMB = 48;
    /** A burst of new-terrain uploads is spread over this many frames when there is no idle time. */
    public static int uploadSpreadFrames = 4;
    /** Share of the measured frame interval a backlog of uploads may add to one frame when there is no idle time. */
    public static double uploadFrameShare = 0;
    /** Nice value added to background worker threads (Linux). */
    public static int workerNice = 5;
    /** Mesher: one section in this many is also compiled by vanilla and compared (0 = never). */
    public static int mesherVerify = 64;
    /** Mesher: this many sections at the start of a session are all compared. */
    public static int mesherVerifyFirst = 256;

    /** Frame generation: shown frames per real frame: off, 2x, 4x. */
    public static String framegenMode = "2x";
    /** Frame generation: extrapolate (no added latency) or interpolate (smoothest, adds about one real frame). */
    public static String framegenMethod = "extrapolate";
    /** Frame generation: thread (a present thread owns the window) or inline (frames shown from the render thread). */
    public static String framegenPresent = "thread";
    /** Frame generation: the display's refresh rate to assume (0 = detect). */
    public static int framegenRefreshHz = 0;
    /** Frame generation: auto (compute where GL 4.3 is there), compute, fragment. */
    public static String framegenPath = "auto";
    /** Display-rate camera: presents per second to aim for (0 = the display's refresh rate). */
    public static int drcTargetHz = 0;
    /** Display-rate camera: when present points run: auto (only when the CPU is the limit), always. */
    public static String drcPointsWhen = "auto";
    /** Display-rate camera: largest turn shown by one warp, in tenths of a degree (bigger turns wait for real frames). */
    public static int drcMaxTurn10 = 150;
    /** Render scale with render.scale on: auto (per device), or a fixed percent per axis (90, 75, 66 = two thirds, 50). */
    public static final List<String> RENDER_SCALE_MODES = List.of("auto", "90", "75", "66", "50");
    public static volatile String renderScaleMode = "auto";
    /** Shadow quality of shader packs: auto (per device), off (the pack's values), or 75 or 50 percent resolution. */
    public static final List<String> SHADOW_QUALITY_MODES = List.of("auto", "off", "75", "50");
    public static volatile String shadowQualityMode = "auto";
    /** shaders.fastRendering, one of {@link HardwareDefaults#FAST_MODES}. */
    public static volatile String fastRendering = "auto";
    /** shaders.shadowReuse: the shadow map of a pack may serve more than one frame while the light moves. */
    public static volatile boolean shadowReuse = true;
    /** There were settings of the game before Antimatter's first start here: a player's or a modpack's own. */
    public static boolean playedBefore;
    /** Upscale sharpening while the render scale is under 100 percent: auto (50), off, or a strength in percent. */
    public static final String SHARPEN_KEY = HardwareDefaults.SHARPEN_KEY;
    public static final List<String> SHARPEN_MODES = List.of("auto", "off", "25", "50", "75", "100");
    public static volatile String sharpenMode = "auto";
    /** Distant Terrain with terrain.farTerrain on: auto (simplified on integrated graphics), full or simplified. */
    public static volatile String farTerrainMode = "auto";
    /**
     * First start in this instance: pending (apply the recommended video settings for this device once, at the next
     * start), done (applied), or false (never; {@code -Dantimatter.firstBoot=false} skips it for one launch).
     */
    public static final String FIRST_BOOT_KEY = "firstBoot";
    public static volatile String firstBoot = "pending";

    private Config() {
    }

    /** What the video settings aim for ({@link rip.antimatter.early.Goal}), and the values that were set for it. */
    public static volatile String videoGoal = "none", videoGoalValues = "", videoGoalLearned = "", videoGoalLocks = "";
    public static volatile String videoGoalOwn = "";

    private static void declare() {
        framesInFlight = bounded("pacing.framesInFlight", 2,
                "Frames the GPU may queue: 1 = lowest latency, 2 = default, 0 = driver decides.", 0, 3);
        mouseMode = choice("mouse.mode", "auto",
                "Mouse resampling: auto (only when it helps), always, off.", "auto", "always", "off");
        bootLateThreads = bounded("boot.lateThreads", 0,
                "Threads for the background part of the first load while the title screen is not up yet, 0 = half the cores.", 0, 256);
        bootSplitLater = flag("boot.splitLater", true,
                "Resource pack changes made on the menus also return to the menu early and finish in the background.");
        bootFrameBudgetMs = bounded("boot.frameBudgetMs", 8,
                "Game thread time per frame given to the background part of the first load, in ms.", 1, 100);
        bootJoinBudgetMs = bounded("boot.joinBudgetMs", 100,
                "Same while a world or server join waits for the background load (a loading screen is up), in ms.", 1, 1000);
        inventoryBlur = Math.clamp(integer(INVENTORY_BLUR_KEY, 0,
                "Blur behind inventories and containers, 0 (off) to 10."), 0, 10);
        inventoryDimming = Math.clamp(integer(INVENTORY_DIMMING_KEY, 50,
                "Darken the world behind containers. 0 is clear, 50 is Minecraft's default and 100 is opaque."), 0, 100);
        if (safe) {
            inventoryBlur = 0;
            inventoryDimming = 50;
        }
        hudFps = string("hud.fps", "off", "Overlay mode: off, fps, performance. Legacy left and right still work.").toLowerCase(java.util.Locale.ROOT);
        hudCorner = string("hud.corner", "left", "Overlay corner: left, right, bottomLeft, bottomRight.");
        if ("right".equals(hudFps)) {
            hudCorner = "right";
        }
        zoomMode = string("zoom.mode", "off", "Zoom while its key (Controls, C) is held: off, normal (four times as close) or scroll (the mouse wheel changes how close).").toLowerCase(java.util.Locale.ROOT);
        if (!zoomMode.equals("normal") && !zoomMode.equals("scroll")) zoomMode = "off";
        zoomCinematic = Boolean.parseBoolean(string("zoom.cinematic", "true", "While zooming the camera follows the mouse slowly."));
        hudSize = string("hud.size", "normal", "Overlay size: small, normal, large.");
        landDistance = Math.clamp(integer("land.distance", 0, "Distant Land: how many chunks it goes, 32 to 1024. 0: as far as this computer can without losing speed."), 0, 1024);
        landDetail = string("land.detail", "auto", "Distant Land: auto, low, medium, high or ultra.");
        themeSettings = Boolean.parseBoolean(string("theme.settings", "true", "Antimatter's look for Video Settings and the shader screens."));
        themeGame = Boolean.parseBoolean(string("theme.game", "false", "Antimatter's look for all of Minecraft's menus."));
        rip.antimatter.early.Tint.saved(string(rip.antimatter.early.Tint.KEY, "FFFFFF", "The color of Antimatter's menus, its loading screen and the overlay, as a hex code."));
        loadingScreen = !"minecraft".equalsIgnoreCase(string(rip.antimatter.early.VideoPages.LOADING, "antimatter", "The picture while the game loads: antimatter or minecraft."));
        videoGoal = string(rip.antimatter.early.Goal.KEY, "none", "What the video settings aim for: fps (the highest frame rate), default (looks like Minecraft), graphics (the best graphics at the refresh rate of the monitor), custom (your own settings), or none (nothing chosen yet).");
        videoGoalValues = string(rip.antimatter.early.Goal.VALUES_KEY, "", "The values video.goal has set. As soon as one of them has another value, your own settings count (custom).");
        videoGoalOwn = string(rip.antimatter.early.Goal.OWN_KEY, "", "Your own settings from before a preset was chosen: a click on Custom brings them back.");
        videoGoalLearned = string("video.goalLearned", "", "Best Graphics: the values this computer came to rest at, by graphics card, window size and refresh rate.");
        videoGoalLocks = string(rip.antimatter.early.Goal.LOCKS_KEY, "", "Best Graphics: the settings you have locked, with their values. It adjusts all others.");
        landFog = Math.clamp(integer("land.fog", 100, "Distant Land: how thick its fog is in percent, 0 (a clear view) to 200."), 0, 200);
        landSpeed = string("land.speed", "auto", "Distant Land: how fast it is built. auto, gentle or fast.");
        landNear = string("land.near", "auto", "Distant Land on a server that sends it: auto asks the server for fewer real chunks, never fewer than 12, when this computer stutters with the render distance you chose. full always takes all of them.");
        benchAgreed = Boolean.parseBoolean(string("bench.agreed", "false", "The page about what a benchmark report holds has been read and agreed to."));
        capeOwners = string("cosmetics.capeOwners", "", "Accounts on this computer that have a cape already, as a one-way hash.");
        showCapes = !safe && bool("cosmetics.capes", false, "Look up published Antimatter capes for visible players.");
        stallThresholdMs = bounded("probe.stallThresholdMs", 0,
                "Long frame threshold for stall forensics in ms, 0 = automatic.", 0, 10_000);
        stallStepAside = flag("probe.stallStepAside", true,
                "After the GPU held the render thread asleep in the graphics driver 2 s or more in a world, the newest GPU paths step aside one at a time (page draws, occlusion, compaction, region store); remembered per GPU and driver only after two sessions or a confirmed reset, for 3 launches.");
        replayVerifyMs = bounded("replay.verifyMs", replayVerifyMs,
                "Replay: ms between re-checks of each cached block entity (lower = faster self-correction, more CPU).", 50, 60_000);
        replayCaptureBudget = bounded("replay.captureBudget", replayCaptureBudget,
                "Replay: block entities captured per frame while proving them static.", 1, 100_000);
        replayAnyOpaque = bounded("replay.anyOpaque", replayAnyOpaque,
                "Replay: 1 = also batch opaque render types of block entities with no blended output, 0 = only vanilla's fixed sheets.", 0, 1);
        guiAtlasMB = bounded("gui.atlasMB", guiAtlasMB,
                "Video memory for the menu icon atlas in MB (least recently used icons are dropped beyond this).", 8, 1024);
        uploadSpreadFrames = bounded("chunks.uploadSpreadFrames", uploadSpreadFrames,
                "Frames a burst of new-terrain uploads is spread over when the frame has no idle time (1 = vanilla-like).", 1, 30);
        uploadFrameShare = bounded("chunks.uploadFramePercent", (int) Math.round(uploadFrameShare * 100),
                "Most a backlog of terrain uploads may lengthen one frame without idle time, in percent of the measured frame interval (0 = no cap; old uploads always run).", 0, 100) / 100.0;
        workerNice = bounded("threads.workerNice", workerNice,
                "How much lower background workers run than the render thread (Linux nice steps, 1 to 19).", 1, 19);
        framegenMode = string("framegen.mode", framegenMode,
                "Frame generation: shown frames per real frame: off, 2x, 4x (with frame.generation=true; also in Video Settings).").toLowerCase(java.util.Locale.ROOT);
        framegenMethod = choice("framegen.method", framegenMethod,
                "Frame generation: extrapolate (no added latency) or interpolate (smoothest, shows real frames about one frame later).", "extrapolate", "interpolate");
        framegenRefreshHz = bounded("framegen.refreshHz", framegenRefreshHz,
                "Frame generation: the display's refresh rate to assume, 0 = detect (it stays idle when real frames already reach it).", 0, 1000);
        framegenPresent = choice("framegen.present", framegenPresent,
                "Frame generation: thread (a present thread owns the window and shows generated frames between real ones, also when the GPU is the limit; X11/GLX) or inline (shown from the render thread at present points and in the frame limiter's wait).", "thread", "inline");
        framegenPath = choice("framegen.path", framegenPath,
                "Frame generation: auto (GL 4.3 compute where available), compute, fragment (GL 3.3).", "auto", "compute", "fragment");
        mesherVerify = bounded("terrain.mesherVerify", mesherVerify,
                "Mesher: one section in this many is also compiled by vanilla and compared byte for byte (0 = never).", 0, 1_000_000);
        mesherVerifyFirst = bounded("terrain.mesherVerifyFirst", mesherVerifyFirst,
                "Mesher: this many sections at the start of a session are all compared.", 0, 1_000_000);
        drcTargetHz = bounded("drc.targetHz", drcTargetHz,
                "Display-rate camera: presents per second to aim for, 0 = the display's refresh rate.", 0, 1000);
        drcPointsWhen = choice("drc.pointsWhen", drcPointsWhen,
                "Display-rate camera: when present points run: auto (only while the CPU is the limit), always.", "auto", "always");
        drcMaxTurn10 = bounded("drc.maxTurn10", drcMaxTurn10,
                "Display-rate camera: largest turn one warp may show, in tenths of a degree.", 1, 900);
        // A live setting of the Video Settings row, so it stays out of the restart-only tuning list.
        renderScaleMode = string(HardwareDefaults.SCALE_MODE_KEY, "auto",
                "Render scale with render.scale on: auto (chosen for this graphics device), or the world's resolution in percent of the window per axis: 90, 75, 66 or 50.").toLowerCase(java.util.Locale.ROOT);
        if (!RENDER_SCALE_MODES.contains(renderScaleMode)) renderScaleMode = "auto";
        shadowQualityMode = string(HardwareDefaults.SHADOW_KEY, "auto",
                "Shadow quality of shader packs: auto (chosen for this graphics device), off (the pack's own shadow settings), or 75 or 50 (percent of the pack's shadow map resolution with a shadow distance cap).").toLowerCase(java.util.Locale.ROOT);
        if (!SHADOW_QUALITY_MODES.contains(shadowQualityMode)) shadowQualityMode = "auto";
        fastRendering = string(HardwareDefaults.FAST_KEY, "auto",
                "Fast Rendering of shader packs: auto (chosen for this graphics device), off, or 67, 58, 50, 40, 33 or 25 (percent of the width and height a pack draws; the full picture is put together from several frames).").toLowerCase(java.util.Locale.ROOT);
        if (!HardwareDefaults.FAST_MODES.contains(fastRendering)) fastRendering = "auto";
        shadowReuse = bool(HardwareDefaults.SHADOW_REUSE_KEY, true, "Shader packs: true draws the shadow map of the land every few frames while the sun and the camera move, false in every frame.");
        sharpenMode = string(SHARPEN_KEY, "auto",
                "Upscale sharpening while the render scale is under 100 percent (plain world and shader packs): auto (50 percent strength), off (a plain linear upscale), or a strength of 25, 50, 75 or 100 percent.").toLowerCase(java.util.Locale.ROOT);
        if (!SHARPEN_MODES.contains(sharpenMode)) sharpenMode = "auto";
        farTerrainMode = string(HardwareDefaults.FAR_TERRAIN_MODE_KEY, "auto",
                "Distant Terrain with terrain.farTerrain on: auto (simplified on integrated graphics, full on discrete or unknown graphics), full, or simplified (terrain beyond two thirds of the render distance is built with fewer polygons).").toLowerCase(java.util.Locale.ROOT);
        if (!HardwareDefaults.FAR_TERRAIN_MODES.contains(farTerrainMode)) farTerrainMode = "auto";
        firstBoot = string(FIRST_BOOT_KEY, "pending",
                "First start: pending applies the recommended video settings for this device once at the next start "
                + "(render distance, simulation distance, graphics, clouds, particles, entity distance, mipmap levels, "
                + "biome blend), done means they were applied, false never applies them.").toLowerCase(java.util.Locale.ROOT);
        memLazyPrebake = choice("mem.lazyPrebake", memLazyPrebake,
                "Lazy models: what is baked in the background once loading is done: none (only what is used, default), blocks (every block state model), all.", "none", "blocks", "all");
        oledIdleSeconds = bounded("terrain.oledIdleSeconds", oledIdleSeconds,
                "OLED world: a section outside the cave graph (no turn can show it) and away from the predicted view this long gives its mesh memory back, 0 = only while over budget (default: a section that rejoins the graph can show before it is rebuilt).", 0, 100_000);
        oledBudgetMB = bounded("terrain.oledBudgetMB", oledBudgetMB,
                "OLED world: terrain mesh memory kept at most, in MB (0 = from the machine: a quarter of video memory, or system memory / 16).", 0, 1_000_000);
        oledMarginDeg = bounded("terrain.oledMarginDeg", oledMarginDeg,
                "OLED world: sections this many degrees outside the view are built ahead (more is added while turning).", 0, 180);
    }

    /** terrain.oled: seconds out of view before a section's mesh memory is given back (0 = budget only). */
    public static int oledIdleSeconds = 0;
    /** terrain.oled: mesh memory budget in MB, 0 = from the machine. */
    public static int oledBudgetMB = 0;
    /** terrain.oled: base margin around the view in degrees. */
    public static int oledMarginDeg = 10;

    /** mem.lazyModels: background bake after loading (none, blocks, all). None: nothing unused costs anything. */
    public static String memLazyPrebake = "none";

    public static synchronized void load(Path configDir) {
        if (loaded) {
            return;
        }
        loaded = true;
        path = configDir.resolve(FILE);
        playedBefore = java.nio.file.Files.isRegularFile(configDir.toAbsolutePath().resolveSibling("options.txt"));
        if (Files.isRegularFile(path)) {
            try {
                String text = read(path);
                if (text.startsWith(MARKER)) {
                    FILE_VALUES.load(new java.io.StringReader(text));
                } else {
                    Log.info("Old development config format in " + path + ", starting from defaults.");
                    keep();
                }
            } catch (IOException | IllegalArgumentException e) {
                Log.warn("Could not read " + path + ", using defaults (the file is kept as " + FILE + ".unreadable): " + e);
                keep();
            }
        }
        String set = System.getProperty("antimatter.set", "");
        for (String kv : set.split(",")) {
            int eq = kv.indexOf('=');
            if (eq > 0) {
                OVERRIDES.setProperty(kv.substring(0, eq).trim(), kv.substring(eq + 1).trim());
            }
        }
        if (!OVERRIDES.isEmpty()) {
            Log.info("Session overrides: " + set);
        }
        safe = Boolean.getBoolean("antimatter.safe") || "true".equalsIgnoreCase(System.getenv("ANTIMATTER_SAFE"));
        apply();
        START_VALUES.putAll(FILE_VALUES);
        save();
        if (safe) {
            Log.info("Safe mode: every feature is off for this session.");
        }
    }

    /** The file is written new right after this: the player's own lines stay next to it. */
    private static void keep() {
        try {
            Files.copy(path, path.resolveSibling(FILE + ".unreadable"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            Log.warn("Could not keep a copy of " + path + ": " + e);
        }
    }

    /** Use the active adapter once it is available. Never persist auto values as player choices. */
    public static synchronized void recommend(HardwareDefaults detected) {
        hardware = detected;
        var kind = rip.antimatter.machine.Machine.gpuKind;
        capeNow = HardwareDefaults.capeFits(kind, rip.antimatter.machine.Machine.glRenderer, Runtime.getRuntime().availableProcessors());
        boolean known = kind != HardwareDefaults.GpuKind.UNKNOWN;
        landFits = decided(Feature.DISTANT_LAND, HardwareDefaults.landFits(), known);
        capeFits = decided(Feature.CAPE_PHYSICS, capeNow, known);
        for (Feature f : Feature.values()) {
            if (!device(f)) continue;
            boolean enabled = bool(f.id, recommended(f), f.description);
            f.on = !safe && enabled && f.canTurnOnNow();
        }
        if (path != null && !safe) save();
    }

    /** Other defaults apply when Antimatter is the only mod: read those switches again. Before the patches are chosen. */
    static synchronized void solo() {
        for (Feature f : Solo.EXTRA) {
            f.on = bool(f.id, recommended(f), f.description) && !safe && !Guard.blocked(f);
        }
        if (path != null && !safe) save();
    }

    public static synchronized boolean recommended(Feature f) {
        if (Solo.on() && Solo.extra(f)) return true;
        return f == Feature.DISTANT_LAND ? landFits : f == Feature.CAPE_PHYSICS ? capeFits : HardwareDefaults.KEYS.contains(f.id) ? hardware.value(f.id) : f.defaultOn;
    }

    /** What these two start with. False and true until the graphics card is known: nearly every computer is fast enough for a cape. */
    private static boolean landFits, capeFits = true;
    /** The capes for the hardware that is in the computer right now. It counts from the moment the player asks for the defaults. */
    private static boolean capeNow = true;
    static final String DECIDED = "device.";

    /**
     * New hardware changes what the defaults are, never what is set: both switches keep what this computer got at the
     * first start; the capes until the player presses High FPS.
     */
    static boolean decided(Feature f, boolean now, boolean known) {
        String key = DECIDED + f.id, before = string(key, "", "What " + f.id + " starts with here, decided at the first start.");
        if (!before.isEmpty()) return Boolean.parseBoolean(before);
        if (known) FILE_VALUES.setProperty(key, Boolean.toString(now));
        return now;
    }

    /** Its default depends on the computer, so what the player chose is always written down. */
    private static boolean device(Feature f) {
        return HardwareDefaults.KEYS.contains(f.id) || f == Feature.DISTANT_LAND || f == Feature.CAPE_PHYSICS;
    }

    /** The recommendations for the active adapter (render scale percents included). */
    public static synchronized HardwareDefaults hardware() {
        return hardware;
    }

    public static synchronized boolean hardwareCustomized() {
        return HardwareDefaults.KEYS.stream().anyMatch(FILE_VALUES::containsKey)
                || HardwareDefaults.SCALE_KEYS.stream().anyMatch(FILE_VALUES::containsKey)
                || FILE_VALUES.containsKey(HardwareDefaults.SHADOW_KEY) || FILE_VALUES.containsKey(HardwareDefaults.FAST_KEY) || FILE_VALUES.containsKey(SHARPEN_KEY)
                || FILE_VALUES.containsKey(HardwareDefaults.FAR_TERRAIN_MODE_KEY) || FILE_VALUES.containsKey(Feature.FAR_TERRAIN.id);
    }

    private static boolean hardwareKnown() {
        return rip.antimatter.machine.Machine.gpuKind != HardwareDefaults.GpuKind.UNKNOWN;
    }

    /**
     * Stage only the settings for which this device has a recommendation. The render scale returns to Auto at once when
     * its hooks are in, and the shadow quality, Fast Rendering and upscale sharpening return to Auto at once (measured Benchmark values
     * are kept, Auto uses them). Distant Land is a matter of its own: neither the switch nor its distance, detail and speed change here.
     */
    public static synchronized void restoreRecommended() {
        FILE_VALUES.remove(Feature.CAPE_PHYSICS.id);
        capeFits = capeNow;
        if (hardwareKnown()) FILE_VALUES.setProperty(DECIDED + Feature.CAPE_PHYSICS.id, Boolean.toString(capeNow));
        if (!safe && !overridden(Feature.CAPE_PHYSICS.id)) Feature.CAPE_PHYSICS.on = capeFits && Feature.CAPE_PHYSICS.canTurnOnNow();
        HardwareDefaults.KEYS.forEach(FILE_VALUES::remove);
        HardwareDefaults.SCALE_KEYS.forEach(FILE_VALUES::remove);
        if (!overridden(HardwareDefaults.SCALE_MODE_KEY)) renderScaleMode = "auto";
        FILE_VALUES.remove(HardwareDefaults.SHADOW_KEY);
        if (!overridden(HardwareDefaults.SHADOW_KEY)) shadowQualityMode = "auto";
        FILE_VALUES.remove(HardwareDefaults.FAST_KEY);
        if (!overridden(HardwareDefaults.FAST_KEY)) fastRendering = "auto";
        FILE_VALUES.remove(SHARPEN_KEY);
        if (!overridden(SHARPEN_KEY)) sharpenMode = "auto";
        FILE_VALUES.remove(HardwareDefaults.FAR_TERRAIN_MODE_KEY);
        if (!overridden(HardwareDefaults.FAR_TERRAIN_MODE_KEY)) farTerrainMode = "auto";
        FILE_VALUES.remove(Feature.FAR_TERRAIN.id);
        if (!safe && !overridden(Feature.FAR_TERRAIN.id)) Feature.FAR_TERRAIN.on = Feature.FAR_TERRAIN.canTurnOnNow();
        if (!safe && !overridden(HardwareDefaults.SCALE_KEY)) Feature.RENDER_SCALE.on = Feature.RENDER_SCALE.canTurnOnNow();
        if (path != null) save();
    }

    private static void apply() {
        for (Feature f : Feature.values()) {
            f.on = bool(f.id, recommended(f), f.description) && !safe;
        }
        declare();
    }

    /**
     * Persist a feature switch from the settings screen. Off takes effect now. On takes effect now only when the
     * feature's mixins were applied at startup and nothing switched it off for the session (a failure, a compat rule,
     * safe mode); otherwise from the next launch. Returns whether the live switch now matches {@code on}.
     */
    public static synchronized boolean setFeature(Feature f, boolean on) {
        store(f, on);
        f.on = on && f.canTurnOnNow();
        if (path != null) {
            save();
        }
        return f.on == on;
    }

    public static synchronized void setInventoryDimming(int value) {
        if (safe || overridden(INVENTORY_DIMMING_KEY)) return;
        inventoryDimming = Math.clamp(value, 0, 100);
        set(INVENTORY_DIMMING_KEY, Integer.toString(inventoryDimming));
    }

    public static synchronized void setLoadingScreen(boolean ours) {
        if (safe || overridden(rip.antimatter.early.VideoPages.LOADING)) return;
        loadingScreen = ours;
        set(rip.antimatter.early.VideoPages.LOADING, ours ? "antimatter" : "minecraft");
    }

    /** A live slider, excluded from the restart-only tuning controls. */
    public static synchronized void setInventoryBlur(int value) {
        if (safe || overridden(INVENTORY_BLUR_KEY)) return;
        inventoryBlur = Math.clamp(value, 0, 10);
        set(INVENTORY_BLUR_KEY, Integer.toString(inventoryBlur));
    }

    /** Persist a tunable chosen in a menu (stored only when it differs from the default). */
    public static synchronized void set(String key, String value) {
        String def = DEFAULTS.get(key);
        if (value.equals(def)) {
            FILE_VALUES.remove(key);
        } else {
            FILE_VALUES.setProperty(key, value);
        }
        if (path != null) {
            save();
        }
    }

    /** What the player chose (or the default), ignoring session overrides and failures. */
    /** Whether the file says nothing about it: an older version wrote it. */
    public static synchronized boolean unset(Feature f) {
        return FILE_VALUES.getProperty(f.id) == null;
    }

    public static synchronized boolean fileValue(Feature f) {
        String v = FILE_VALUES.getProperty(f.id);
        if (v == null) {
            return recommended(f);
        }
        return v.trim().equalsIgnoreCase("true") || recommended(f) && !v.trim().equalsIgnoreCase("false");
    }

    /** What stands in the file under this name, or null. */
    public static synchronized String fileText(String key) {
        return FILE_VALUES.getProperty(key);
    }

    public static boolean safeMode() { return safe; }

    /** The config folder, or null before {@link #load}. */
    public static synchronized Path dir() {
        return path == null ? null : path.getParent();
    }

    private static int bounded(String key, int def, String help, int min, int max) {
        TUNING.put(key, new Tuning(key, help, Integer.toString(def), min, max, List.of()));
        return Math.max(min, Math.min(max, integer(key, def, help)));
    }

    private static String choice(String key, String def, String help, String... choices) {
        TUNING.put(key, new Tuning(key, help, def, 0, 0, List.of(choices)));
        String v = string(key, def, help).toLowerCase(java.util.Locale.ROOT);
        return List.of(choices).contains(v) ? v : def; // a typing error in the file is no choice
    }

    private static boolean flag(String key, boolean def, String help) {
        TUNING.put(key, new Tuning(key, help, Boolean.toString(def), 0, 0, List.of("true", "false")));
        return bool(key, def, help);
    }

    public static List<Tuning> tuning() {
        return List.copyOf(TUNING.values());
    }

    public static synchronized String fileValue(Tuning tuning) {
        return FILE_VALUES.getProperty(tuning.key, tuning.initial);
    }

    /** Structural changes are staged for the next launch so partially enabled mixins never run. */
    public static synchronized boolean changed(String key) {
        String def = DEFAULTS.getOrDefault(key, "");
        return !START_VALUES.getProperty(key, def).equals(FILE_VALUES.getProperty(key, def));
    }

    /** Launch overrides have precedence over menu changes and must stay out of the file. */
    public static synchronized boolean overridden(String key) {
        return OVERRIDES.containsKey(key) || System.getProperty("antimatter." + key) != null;
    }

    private static void store(Feature f, boolean enabled) {
        if (enabled == f.defaultOn && !device(f) && !Solo.extra(f)) {
            FILE_VALUES.remove(f.id);
        } else {
            FILE_VALUES.setProperty(f.id, Boolean.toString(enabled));
        }
    }

    public static synchronized void stage(List<Feature> members, boolean enabled) {
        for (Feature f : members) {
            store(f, enabled);
        }
        if (path != null) {
            save();
        }
    }

    private static String raw(String key) {
        String v = OVERRIDES.getProperty(key);
        if (v == null) {
            v = System.getProperty("antimatter." + key); // -Dantimatter.<key>=value, one launch only
        }
        return v != null ? v : FILE_VALUES.getProperty(key);
    }

    private static boolean bool(String key, boolean def, String comment) {
        COMMENTS.put(key, comment);
        DEFAULTS.put(key, Boolean.toString(def));
        String v = raw(key);
        if (v != null && (v.trim().equalsIgnoreCase("true") || v.trim().equalsIgnoreCase("false"))) {
            return Boolean.parseBoolean(v.trim());
        }
        return def;
    }

    public static int integer(String key, int def, String comment) {
        COMMENTS.put(key, comment);
        DEFAULTS.put(key, Integer.toString(def));
        String v = raw(key);
        if (v != null) {
            try {
                return Integer.parseInt(v.trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return def;
    }

    public static String string(String key, String def, String comment) {
        COMMENTS.put(key, comment);
        DEFAULTS.put(key, def);
        String v = raw(key);
        if (v != null && !v.isBlank()) {
            return v.trim();
        }
        return def;
    }

    /**
     * The file as text, whatever editor saved it last: Windows' Notepad may put a mark in front of it or use the
     * system's own letters, and a strict reader would refuse the whole file.
     */
    static String read(Path file) throws IOException {
        String text = new String(Files.readAllBytes(file), java.nio.charset.StandardCharsets.UTF_8);
        return text.startsWith("\uFEFF") ? text.substring(1) : text;
    }

    /** The whole new file or the old one, never half of it: a full disk or a killed game would else leave an empty file, and the next start would forget every setting. */
    static void write(Path file, String text) throws IOException {
        Path real = Files.isSymbolicLink(file) && Files.exists(file) ? file.toRealPath() : file;
        Path beside = real.resolveSibling(FILE + "." + ProcessHandle.current().pid() + ".new"); // two games may share one folder
        try {
            Files.writeString(beside, text);
            Files.move(beside, real, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AccessDeniedException | java.nio.file.AtomicMoveNotSupportedException notHere) { // a folder that takes no new file, or a file held open on Windows
            Files.deleteIfExists(beside);
            Files.writeString(real, text);
        } catch (IOException e) {
            Files.deleteIfExists(beside);
            throw e;
        }
    }

    private static void save() {
        try {
            Files.createDirectories(path.getParent());
            StringBuilder sb = new StringBuilder(MARKER).append('\n');
            sb.append("# Antimatter settings. Leave defaults in place unless you want to override a setting.\n");
            sb.append("# Lines starting with # show the default. Remove the # and change the value to override it.\n");
            sb.append("# Start with -Dantimatter.safe=true (or ANTIMATTER_SAFE=true) to turn everything off once.\n");
            for (Map.Entry<String, String> e : COMMENTS.entrySet()) {
                String key = e.getKey();
                String def = DEFAULTS.get(key);
                String user = FILE_VALUES.getProperty(key);
                sb.append("\n# ").append(e.getValue()).append('\n');
                if (user != null && (!user.trim().equals(def) || HardwareDefaults.KEYS.contains(key) || key.equals(Feature.DISTANT_LAND.id) || key.equals(Feature.CAPE_PHYSICS.id) || SOLO_KEYS.contains(key))) {
                    sb.append(key).append('=').append(user.trim()).append('\n');
                } else {
                    sb.append('#').append(key).append('=').append(def).append('\n');
                }
            }
            String text = sb.toString();
            if (!Files.isRegularFile(path) || !read(path).equals(text)) {
                write(path, text);
            }
        } catch (IOException e) {
            Log.warn("Could not write " + path + ": " + e);
        }
    }
}
