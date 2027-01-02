package rip.antimatter.early;

import java.lang.management.ManagementFactory;
import java.util.Locale;
import java.util.Set;

/** Shared by the instant video screen and the game. Only the active GL adapter counts. */
public final class HardwareDefaults {
    private final boolean limitWorkers;
    private final boolean longerReuse;
    private final boolean directSolids;
    private final boolean heapRoom;
    private final int worldScale;
    private final int packScale;

    public HardwareDefaults(boolean limitWorkers, boolean longerReuse, boolean directSolids, boolean heapRoom,
                               int worldScale, int packScale) {
        this.limitWorkers = limitWorkers;
        this.longerReuse = longerReuse;
        this.directSolids = directSolids;
        this.heapRoom = heapRoom;
        this.worldScale = worldScale;
        this.packScale = packScale;
    }

    public boolean limitWorkers() { return limitWorkers; }
    public boolean longerReuse() { return longerReuse; }
    public boolean directSolids() { return directSolids; }
    public boolean heapRoom() { return heapRoom; }
    public int worldScale() { return worldScale; }
    public int packScale() { return packScale; }

    @Override public boolean equals(Object value) {
        if (value == this) return true;
        if (!(value instanceof HardwareDefaults)) return false;
        HardwareDefaults that = (HardwareDefaults) value;
        return this.limitWorkers == that.limitWorkers
                && this.longerReuse == that.longerReuse
                && this.directSolids == that.directSolids
                && this.heapRoom == that.heapRoom
                && this.worldScale == that.worldScale
                && this.packScale == that.packScale;
    }

    @Override public int hashCode() {
        return java.util.Objects.hash(this.limitWorkers, this.longerReuse, this.directSolids, this.heapRoom, this.worldScale, this.packScale);
    }

    public enum GpuKind { DISCRETE, INTEGRATED, SOFTWARE, UNKNOWN }

    /** Render scale classes of the active adapter: only integrated graphics get an automatic scale. */
    public enum GpuClass { NONE, IGPU_LOW, IGPU_MID }

    /** Render scale settings: the switch and the chosen mode, reset together by Restore Recommended Settings. */
    public static final String SCALE_KEY = "render.scale";
    public static final String SCALE_MODE_KEY = "render.scaleMode";
    public static final Set<String> SCALE_KEYS = Old.set(SCALE_KEY, SCALE_MODE_KEY);

    public static final String RESTORE = "Restore Recommended Settings";
    public static final String RESET_KEY = "restoreHardwareDefaults";
    public static final Set<String> KEYS = Old.set("threads.limitWorkers", "terrain.longerReuse",
            "terrain.directSolids", G1Room.KEY);
    public static final HardwareDefaults STANDARD = new HardwareDefaults(false, false, false, false);
    /** Displays up to this many pixels get a lighter automatic scale, from {@link #LARGE_DISPLAY} a stronger one. */
    static final long SMALL_DISPLAY = 1_100_000L;
    static final long LARGE_DISPLAY = 3_600_000L;

    /** Without render scale recommendations (100 percent: off). */
    public HardwareDefaults(boolean limitWorkers, boolean longerReuse, boolean directSolids, boolean heapRoom) {
        this(limitWorkers, longerReuse, directSolids, heapRoom, 100, 100);
    }
    private static final long GIB = 1L << 30;

    public boolean value(String key) {
        switch (key) {
            case "threads.limitWorkers": return limitWorkers;
            case "terrain.longerReuse": return longerReuse;
            case "terrain.directSolids": return directSolids;
            case G1Room.KEY: return heapRoom;
            default: throw new IllegalArgumentException(key);
        }
    }

    /** Distant Land is off on every computer until the player turns it on. Then distance, detail and speed start on Auto and find out themselves what fits. */
    public static boolean landFits() {
        return false;
    }

    /**
     * Capes bend from the start on nearly every computer. Not on the weakest: old or small integrated graphics next to
     * four threads or fewer (DeviceTable.FEW_THREADS), and a processor that has to draw the pictures too.
     */
    public static boolean capeFits(GpuKind kind, String renderer, int threads) {
        return kind != GpuKind.SOFTWARE && !(classOf(kind, null, renderer) == GpuClass.IGPU_LOW && threads <= DeviceTable.FEW_THREADS);
    }

    /** On more threads than this Minecraft gives its game thread a raised priority by itself. */
    public static final int GAME_RAISES_ABOVE = 4;

    // Scale up on high-core systems. Never enlarge an already smaller game pool.
    // On two cores with four threads the game takes three: with the picture, the world and Java's own work that is one too many, and the picture waits. One worker on two threads was tried too (December, two runs each): better in flight, worse with many mobs and in new land.
    public static int workerLimit(int threads) {
        return threads <= DeviceTable.FEW_THREADS ? 2 : Math.max(4, (threads + 3) / 4);
    }

    public static boolean heapRoom(long ram, long heap) {
        // More committed memory trades RAM for fewer pauses. Leave at least two
        // heap sizes outside Java, including room for native and graphics memory.
        return ram >= 8 * GIB && heap >= 2 * GIB && heap <= ram / 3;
    }

    public static HardwareDefaults choose(GpuKind kind, boolean indirect, int threads, long ram, long heap) {
        // Integrated graphics compete with game workers for power and bandwidth.
        // From five threads up a small pool already leaves little room for loading. With four or fewer the picture needs the room more.
        boolean shared = kind == GpuKind.INTEGRATED;
        boolean workers = shared ? threads >= 6 : kind == GpuKind.DISCRETE && threads >= 8;
        if ((shared || kind == GpuKind.DISCRETE) && threads > 0 && threads <= DeviceTable.FEW_THREADS) workers = true;
        // Direct submission trades render-thread work for fewer GPU command reads.
        // Keep the normal batching path on small CPUs and unsupported drivers.
        boolean direct = shared && indirect && threads >= 8;
        return new HardwareDefaults(workers, shared && indirect, direct, heapRoom(ram, heap));
    }

    /**
     * As {@link #choose(GpuKind, boolean, int, long, long)}, plus the automatic render scale for the world without and
     * with a shader pack, in percent per axis (100 = off), from the adapter's class and the display's pixel count
     * ({@code displayPixels} 0 or less: unknown, treated as a normal display).
     */
    public static HardwareDefaults choose(GpuKind kind, boolean indirect, int threads, long ram, long heap,
                                          String renderer, long displayPixels) {
        HardwareDefaults base = choose(kind, indirect, threads, ram, heap);
        int[] scale = autoScale(classOf(kind, null, renderer), displayPixels);
        return new HardwareDefaults(base.limitWorkers, base.longerReuse, base.directSolids, base.heapRoom, scale[0], scale[1]);
    }

    /**
     * The automatic scale table: {plain, shader pack} in percent. Shader packs are bound by per-pixel shading on
     * integrated graphics, so they render at a lower internal resolution there. Measured on a Meteor Lake laptop
     * (IGPU_MID, normal display): 50 percent gave 1.64x the average and 1.80x the 1% low of full resolution, 66 percent
     * gave 1.44x and 1.63x, and the Benchmark's measured rule picks 50 percent there, so the normal display cell is 50.
     * Plain Antimatter is bound by geometry and by the shared power limit instead: at 1600 by 900 with Fast graphics
     * and very high frame rates, 90 percent measured 24% slower and 75 percent 15% slower than full resolution, yet in
     * real play on the same laptop at its native 1920 by 1200 with Fancy graphics scaling helps clearly (less fill and
     * bandwidth inside the shared power budget), and 75 percent is the better of the two reduced steps, so plain
     * rendering starts at {@link #PLAIN_MID_PERCENT} on normal and large displays. Small displays stay at full
     * resolution on the mid class. The low class is bound by its pixels there too (a Benchmark report, December: UHD 600 at 1366 by 768, the graphics unit
     * was the slower side in three of four frames, with three times the work of the processor), so it may go down as well, and only while that is so
     * ({@code RenderScale.adaptiveOnDevice}). Discrete graphics are never scaled automatically. All of this is the preset Performance; the others draw every pixel.
     * The user setting and the Benchmark's measured choice override this table.
     */
    public static final int PLAIN_MID_PERCENT = 75;
    /** Older integrated parts: never a higher scale than the mid class, so 75 percent on normal and large displays. */
    public static final int PLAIN_LOW_PERCENT = 75;
    public static final int PLAIN_LOW_LARGE_PERCENT = 75;

    public static int[] autoScale(GpuClass gpu, long displayPixels) {
        int size = displayPixels <= 0 ? 1 : displayPixels <= SMALL_DISPLAY ? 0 : displayPixels >= LARGE_DISPLAY ? 2 : 1;
        switch (gpu) {
            case NONE: return new int[]{100, 100};
            case IGPU_MID:
                switch (size) {
                    case 0: return new int[]{100, 75};
                    case 1: return new int[]{PLAIN_MID_PERCENT, 50};
                    default: return new int[]{PLAIN_MID_PERCENT, 50};
                }
            case IGPU_LOW:
                switch (size) {
                    case 0: return new int[]{PLAIN_LOW_PERCENT, 66};
                    case 1: return new int[]{PLAIN_LOW_PERCENT, 50};
                    default: return new int[]{PLAIN_LOW_LARGE_PERCENT, 50};
                }
            default: throw new AssertionError(gpu);
        }
    }

    /** Upscale sharpening: auto, off or a strength in percent. Restore Recommended Settings returns it to auto. */
    public static final String SHARPEN_KEY = "render.upscaleSharpening";
    /** Smooth edges, from the last few frames together. */
    public static final String SMOOTH_KEY = "render.antiAlias";

    /**
     * Distant Terrain (terrain.farTerrain): auto, full or simplified. Restore Recommended Settings and the first start
     * return it to auto, which is simplified on integrated graphics and full on discrete or unknown graphics.
     */
    public static final String FAR_TERRAIN_MODE_KEY = "terrain.farTerrainMode";
    public static final java.util.List<String> FAR_TERRAIN_MODES = Old.list("auto", "full", "simplified");

    /** Whether Distant Terrain's mode builds distant sections simplified on a graphics class. */
    public static boolean farSimplified(String mode, GpuClass gpu) {
        switch (mode == null ? "auto" : mode) {
            case "simplified": return true;
            case "full": return false;
            default: return gpu != GpuClass.NONE;
        }
    }

    /** Shadow quality settings: the mode (auto, off, 75, 50). Restore Recommended Settings returns it to auto. */
    public static final String SHADOW_KEY = "shaders.shadowQuality";

    /*
     * Shadow quality: the starting table for shader packs, refined per device by the Benchmark (a measured value for
     * the renderer replaces the table). Resolution is a percent of the pack's shadowMapResolution, distance a cap in
     * blocks on the pack's shadowDistance (0: the pack's own). Shadow maps cost fill rate and memory bandwidth, which
     * integrated graphics share with the frame, so they start reduced there; discrete graphics keep the pack's values.
     */
    public static final int SHADOW_MID_PERCENT = 50;
    public static final int SHADOW_MID_DISTANCE = 64;
    public static final int SHADOW_LOW_PERCENT = 50;
    public static final int SHADOW_LOW_DISTANCE = 48;
    /** The explicit levels of the setting: 75% resolution with a 96 block cap, 50% with a 64 block cap. */
    public static final int SHADOW_75_DISTANCE = 96;
    public static final int SHADOW_50_DISTANCE = 64;

    /**
     * Whether the shadow map of a shader pack may be used for more than one frame while the sun and the camera move on. Off draws it in every frame, as the pack was made for: shadows
     * then follow the sun without steps. On is faster.
     */
    public static final String SHADOW_REUSE_KEY = "shaders.shadowReuse";
    /** Features that change the picture and belong to the presets: distant terrain drawn a few frames ago, leaves hidden by leaves, land behind the fog. */
    public static final String SURFACE_KEY = "terrain.surface", LEAF_KEY = "terrain.leafCull", FOG_KEY = "terrain.fogCull";

    /** Fast Rendering of shader packs: auto, off or the part of the width and height a pack draws, in percent. */
    public static final String FAST_KEY = "shaders.fastRendering";
    public static final java.util.List<String> FAST_MODES = Old.list("auto", "off", "67", "58", "50", "40", "33", "25");

    /**
     * Whether Fast Rendering exists on this computer: the setting is shown, and packs may use it. Only where it is known to
     * be faster, on a graphics card of its own. On integrated graphics (Meteor Lake, Complementary) it was 18 percent
     * slower: the render scale for packs is at 50 percent there already, and only putting the picture together comes on
     * top. Asked with the graphics of every start, so another card brings the setting back with what was chosen before.
     */
    public static boolean fastFits(GpuKind kind) {
        return kind == GpuKind.DISCRETE;
    }

    /** The automatic shadow quality: {resolution percent (100 = the pack's), distance cap in blocks (0 = none)}. */
    public static int[] autoShadow(GpuClass gpu) {
        switch (gpu) {
            case NONE: return new int[]{100, 0};
            case IGPU_MID: return new int[]{SHADOW_MID_PERCENT, SHADOW_MID_DISTANCE};
            case IGPU_LOW: return new int[]{SHADOW_LOW_PERCENT, SHADOW_LOW_DISTANCE};
            default: throw new AssertionError(gpu);
        }
    }

    /**
     * Render scale class. Discrete, unknown and software renderers are NONE (software stays unscaled so lab parity runs
     * are unchanged). Older and smaller integrated parts are IGPU_LOW; high class integrated parts with discrete class
     * performance (Strix Halo) are NONE; every other integrated part (Iris Xe, Arc integrated graphics, Meteor and Lunar
     * Lake, RDNA 2 and newer APUs with 6 or more compute units, Apple, ambiguous Radeon names) is IGPU_MID.
     */
    public static GpuClass classOf(GpuKind kind, String vendor, String renderer) {
        if (kind != GpuKind.INTEGRATED || renderer == null) return GpuClass.NONE;
        String r = renderer.toLowerCase(Locale.ROOT);
        if (highIntegrated(r)) return GpuClass.NONE;
        if (LOW_INTEGRATED.matcher(r).find()) return GpuClass.IGPU_LOW;
        return GpuClass.IGPU_MID;
    }

    /**
     * Older and smaller integrated parts. Intel: HD, UHD, Iris Plus, Iris Pro and Iris (Gen 7 to Gen 11 and the TGL GT1
     * UHD parts), by marketing name, by Mesa's codename suffix and by the old Mesa DRI codename strings. AMD: GCN APUs
     * (Vega, R2 to R7, HD with a D or G suffix, Kaveri to Stoney) and the 2 compute unit RDNA 2 parts (the Ryzen 7000
     * and 9000 desktop graphics, reported as raphael or raphael_mendocino, and Mendocino's 610M). ARM: Mali, Adreno,
     * PowerVR.
     */
    static final java.util.regex.Pattern LOW_INTEGRATED = java.util.regex.Pattern.compile(String.join("|",
            "uhd graphics", "\\bhd graphics", "iris plus", "iris\\(r\\) plus", "iris\\(r\\) graphics", "iris pro",
            "iris\\(r\\) pro", "\\((kbl|cfl|whl|cml|icl|jsl|ehl|adl-n|skl|bdw|hsw|ivb|snb|byt|chv|glk|apl|bxt|aml)\\b",
            "haswell", "broadwell", "skylake", "kaby ?lake", "coffee ?lake", "whiskey ?lake", "comet ?lake",
            "ivy ?bridge", "sandy ?bridge", "bay ?trail", "cherry ?(view|trail)", "gemini ?lake", "apollo ?lake",
            "\\bgma\\b",
            "vega", "raven", "picasso", "renoir", "lucienne", "cezanne", "green_sardine", "barcelo", "raphael",
            "mendocino", "radeon( ?\\(tm\\))? 610m", "radeon( ?\\(tm\\))? r[2-7] graphics", "radeon( ?\\(tm\\))? hd [0-9]{4}[dg]\\b",
            "kaveri", "kabini", "mullins", "beema", "carrizo", "stoney", "bristol", "gfx90c",
            "mali", "adreno", "powervr"));

    /** Integrated parts with discrete class performance (40 compute unit RDNA 3.5 Strix Halo, Apple's Max and Ultra): no automatic reductions. */
    static boolean highIntegrated(String r) {
        return r.matches(".*radeon(?: ?\\(tm\\))? 80[0-9]0s\\b.*") || r.contains("gfx1151") || r.matches(".*apple m[0-9]+ (?:max|ultra)\\b.*");
    }

    /**
     * Entry class discrete graphics: cards at or below the integrated mid class in throughput (GeForce GT, MX and the
     * old GTX 400 to 750 parts, entry Quadro K, P, NVS and FX parts and the T400 and T600, Radeon R5 and R7 cards, the
     * RX 540 to 560 and HD 5000 to 8000 cards, Iris Xe MAX), and any discrete card that reports 2.5 GiB or less of
     * dedicated memory.
     */
    public static boolean entryDiscrete(GpuKind kind, String renderer, long vramKb) {
        if (kind != GpuKind.DISCRETE) return false;
        if (vramKb > 0 && vramKb <= ENTRY_VRAM_KB) return true;
        return renderer != null && ENTRY_DISCRETE.matcher(renderer.toLowerCase(Locale.ROOT)).find();
    }

    /** Discrete cards with this much dedicated memory or less (2 GB class) count as entry class. */
    static final long ENTRY_VRAM_KB = 2560L << 10;

    static final java.util.regex.Pattern ENTRY_DISCRETE = java.util.regex.Pattern.compile(String.join("|",
            "geforce gt [0-9]{3,4}\\b", "geforce mx ?[0-9]{2,3}\\b", "\\bmx ?[1-5][0-9]0\\b",
            "geforce gtx (4[0-9]{2}|5[0-9]{2}|6[0-9]{2}|7[0-4][0-9]|750)\\b",
            "quadro (k|p)[0-9]{3}\\b", "quadro (nvs|fx)\\b", "nvidia t[46]00\\b", "quadro t[46]00\\b",
            "radeon( ?\\(tm\\))? r[57] [0-9]{3}\\b", "radeon( ?\\(tm\\))? rx 5[456]0x?\\b",
            "radeon( ?\\(tm\\))? hd [5-8][0-9]{3}\\b", "iris\\(r\\) xe max", "\\(dg1\\)"));

    /**
     * The class the hardware tables for quality go by (shadow quality, Distant Terrain Auto): the render scale class,
     * plus entry class discrete cards, which get the integrated mid class there. Render scale itself stays on
     * {@link #classOf} (discrete graphics are never scaled automatically).
     */
    public static GpuClass qualityClass(GpuKind kind, String vendor, String renderer, long vramKb) {
        if (entryDiscrete(kind, renderer, vramKb)) return GpuClass.IGPU_MID;
        return classOf(kind, vendor, renderer);
    }

    /**
     * Video memory as a card size from a free memory reading ({@code GL_ATI_meminfo} reports the free texture pool,
     * not the card's size, and the desktop already holds 0.3 to 2 GiB of it). The reading rounds up to the next common
     * card size when it is within 30% of it, else it stays as read. 0 or less: unknown (-1).
     */
    public static long cardSizeKb(long freeKb) {
        if (freeKb <= 0) return -1;
        long[] gib = {1, 2, 3, 4, 6, 8, 10, 11, 12, 16, 20, 24, 32, 48};
        for (long g : gib) {
            long size = g << 20;
            if (freeKb <= size) return freeKb * 10 >= size * 7 ? size : freeKb;
        }
        return freeKb;
    }

    /** Pixels of the monitor's current mode: the window's monitor in fullscreen, else the primary monitor (0: unknown). */
    public static long displayPixels(long window) {
        try {
            org.lwjgl.opengl.DisplayMode mode = org.lwjgl.opengl.Display.getDesktopDisplayMode();
            return mode == null ? 0 : (long) mode.getWidth() * mode.getHeight();
        } catch (RuntimeException | LinkageError ignored) {
            return 0;
        }
    }

    /** One layer holds RGBA and depth. Reserve space for the entire set before enabling extra copies. */
    public static int surfaceLayers(GpuKind kind, long vramKb, long ram, long heap, int width, int height) {
        if (width < 1 || height < 1 || (long) width * height > 2560L * 1440
                || kind == GpuKind.SOFTWARE || kind == GpuKind.UNKNOWN) return 1;
        long layer = 8L * width * height;
        // Dedicated memory is in KiB. Cap the set at 1/32 of known VRAM.
        // On shared or unreported memory allow 1/64 of RAM left outside the Java heap.
        long budget;
        if (kind == GpuKind.DISCRETE && vramKb > 0) {
            budget = Math.min(vramKb, 4L << 20) * 32;
        } else {
            if (heap <= 0 || ram <= heap) return 1;
            budget = (ram - heap) / 64;
        }
        return budget >= 3 * layer ? 3 : budget >= 2 * layer ? 2 : 1;
    }

    public static long totalRam() {
        try {
            if (ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean)
                return ((com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean()).getTotalPhysicalMemorySize();
        } catch (RuntimeException | LinkageError ignored) {}
        return -1;
    }

    /** Called only on the early window thread. The main renderer probes again after handover. */
    public static HardwareDefaults preview() {
        long ram = totalRam(), heap = Runtime.getRuntime().maxMemory();
        int threads = Runtime.getRuntime().availableProcessors();
        try {
            if (!org.lwjgl.opengl.Display.isCreated()) return choose(GpuKind.UNKNOWN, false, threads, ram, heap);
            org.lwjgl.opengl.ContextCapabilities caps = org.lwjgl.opengl.GLContext.getCapabilities();
            String renderer = org.lwjgl.opengl.GL11.glGetString(org.lwjgl.opengl.GL11.GL_RENDERER);
            GpuKind kind = classify(org.lwjgl.opengl.GL11.glGetString(org.lwjgl.opengl.GL11.GL_VENDOR), renderer);
            // The early preview may precede display initialization.
            return choose(kind, caps.OpenGL43, threads, ram, heap, renderer, 0);
        } catch (RuntimeException | LinkageError ignored) {
            return choose(GpuKind.UNKNOWN, false, threads, ram, heap);
        }
    }

    /** Discrete, integrated... as far as the early window's adapter says. */
    public static GpuKind previewKind() {
        try {
            if (!org.lwjgl.opengl.Display.isCreated()) return GpuKind.UNKNOWN;
            return classify(org.lwjgl.opengl.GL11.glGetString(org.lwjgl.opengl.GL11.GL_VENDOR), org.lwjgl.opengl.GL11.glGetString(org.lwjgl.opengl.GL11.GL_RENDERER));
        } catch (RuntimeException | LinkageError ignored) {
            return GpuKind.UNKNOWN;
        }
    }

    /** The graphics class of the early window's adapter (NONE when unknown). Early window thread only. */
    public static GpuClass previewClass() {
        try {
            if (!org.lwjgl.opengl.Display.isCreated()) return GpuClass.NONE;
            String vendor = org.lwjgl.opengl.GL11.glGetString(org.lwjgl.opengl.GL11.GL_VENDOR);
            String renderer = org.lwjgl.opengl.GL11.glGetString(org.lwjgl.opengl.GL11.GL_RENDERER);
            return classOf(classify(vendor, renderer), vendor, renderer);
        } catch (RuntimeException | LinkageError ignored) {
            return GpuClass.NONE;
        }
    }

    public static GpuKind classify(String vendor, String renderer) {
        if (renderer == null || renderer.trim().isEmpty() || renderer.equals("?")) return GpuKind.UNKNOWN;
        String r = renderer.toLowerCase(Locale.ROOT);
        String v = vendor == null ? "" : vendor.toLowerCase(Locale.ROOT);
        if (r.contains("llvmpipe") || r.contains("softpipe") || r.contains("swrast") || r.contains("swiftshader")
                || r.contains("lavapipe") || r.contains("microsoft basic") || r.contains("svga3d")
                || r.contains("gdi generic")) return GpuKind.SOFTWARE;
        // Paravirtual adapters (virgl, Venus) name the host GPU but run far slower: no table applies.
        if (r.startsWith("virgl") || r.contains("(venus)") || r.contains("virtio")) return GpuKind.UNKNOWN;
        // nouveau runs most cards at boot clocks: no table applies (NVK through Zink names the GeForce and is handled).
        if (v.equals("nouveau") && !r.contains("geforce")) return GpuKind.UNKNOWN;
        // AMD APUs whose names look like cards: Radeon RX Vega 10 and 11 (Ryzen 2000 and 3000), R2 to R7 Graphics,
        // HD with a D or G suffix, and the 80x0S Strix Halo parts.
        if (r.matches(".*radeon(?: ?\\(tm\\))? (?:rx )?vega (?:3|6|7|8|9|10|11)(?: |$).*")
                || r.matches(".*radeon(?: ?\\(tm\\))? r[2-7] graphics.*")
                || r.matches(".*radeon(?: ?\\(tm\\))? hd [0-9]{4}[dg]\\b.*") || highIntegrated(r)) return GpuKind.INTEGRATED;
        if (r.contains("geforce") || r.contains("quadro") || r.contains("tesla") || r.contains("radeon rx")
                || r.contains("radeon pro") || r.contains("radeon(tm) rx") || r.contains("radeon (tm) rx")
                || r.contains("nvidia") || r.contains("firepro")) return GpuKind.DISCRETE;
        if (r.contains("intel") || v.contains("intel")) {
            // Mesa names discrete parts by codename when the marketing name is missing: DG1, DG2 (Alchemist), BMG
            if (r.matches(".*\\((?:dg1|dg2|bmg)\\b.*") || r.contains("iris(r) xe max")) return GpuKind.DISCRETE;
            if (r.contains("arc")) {
                // Arc is used for both add-in cards and integrated graphics.
                if (r.matches(".*arc(?:\\(tm\\))? (?:pro )?[ab][0-9]{2,3}[a-z]?\\b.*")) return GpuKind.DISCRETE;
                if (!r.contains("graphics") && !r.matches(".*arc.* [0-9]{3}[vt]\\b.*")) return GpuKind.UNKNOWN;
            }
            return GpuKind.INTEGRATED;
        }
        if (r.contains("apple") || r.contains("radeon(tm) graphics") || r.contains("radeon graphics")
                || r.matches(".*radeon(?: ?\\(tm\\))? [0-9]{3,4}m(?: |$|\\b).*")
                || r.matches(".*vega (3|6|7|8|9|10|11)(?: |$).*") || r.contains("raphael") || r.contains("rembrandt")
                || r.contains("yellow_carp") || r.contains("phoenix") || r.contains("renoir") || r.contains("cezanne")
                || r.contains("green_sardine") || r.contains("lucienne") || r.contains("barcelo") || r.contains("raven")
                || r.contains("picasso") || r.contains("mendocino") || r.contains("van gogh") || r.contains("vangogh")
                || r.contains("custom gpu") || r.contains("stoney") || r.contains("carrizo") || r.contains("kaveri")
                || r.contains("kabini") || r.contains("mullins") || r.contains("beema") || r.contains("strix")
                || r.contains("krackan") || r.matches(".*\\bgfx(?:90c|1033|1035|1036|1037|1103|1150|1151|1152|1153)(?:_r[0-9])?\\b.*")
                || r.contains("mali") || r.contains("adreno") || r.contains("powervr")) return GpuKind.INTEGRATED;
        if (v.contains("nvidia") || v.contains("amd") || v.contains("ati ") || r.contains("radeon")) return GpuKind.DISCRETE;
        return GpuKind.UNKNOWN;
    }
}
