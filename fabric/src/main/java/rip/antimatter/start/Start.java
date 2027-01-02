package rip.antimatter.start;

import com.mojang.blaze3d.platform.DisplayData;
import com.mojang.blaze3d.platform.MonitorManager;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.platform.WindowEventHandler;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.device.BackendCreationException;
import com.mojang.renderpearl.api.device.GpuBackend;
import com.mojang.renderpearl.api.device.GpuDebugOptions;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.device.GpuSurface;
import com.mojang.renderpearl.api.device.SurfaceException;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.backend.opengl.GlBackend;
import com.mojang.renderpearl.backend.vulkan.VulkanBackend;
import rip.antimatter.early.Instant;
import rip.antimatter.early.Menus;
import rip.antimatter.early.VideoPages;
import org.lwjgl.sdl.SDLEvents;
import org.lwjgl.sdl.SDLHints;
import org.lwjgl.sdl.SDLInit;
import org.lwjgl.sdl.SDLKeyboard;
import org.lwjgl.sdl.SDLMouse;
import org.lwjgl.sdl.SDLSurface;
import org.lwjgl.sdl.SDLTimer;
import org.lwjgl.sdl.SDLVideo;
import org.lwjgl.sdl.SDL_DisplayMode;
import org.lwjgl.sdl.SDL_Event;
import org.lwjgl.sdl.SDL_Surface;
import org.lwjgl.stb.STBImage;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The window from the first moment: opened before the game loads, with the game's own window and graphics classes, showing the
 * title screen drawn by {@link StartPainter}. The game takes over the same window, device and surface when it gets there.
 * Everything here runs on the game's main thread; only files are read and pictures unpacked on others. Any error closes what
 * was opened and the game starts the usual way.
 */
public final class Start {
    /**
     * What the edition knows. minecraft: the version as the game's title names it. more: a jar with the loader's own pictures, or null.
     * others: other mods are installed, so the title of the last start is shown (StartShot), and where there is none only the logo with note under it: their buttons are not known yet.
     * left, top, mods: see StartTitle.Extra, for a start that has nothing noted from the last one.
     */
    public record Plan(String[] args, Path game, Path config, String minecraft, String antimatter, Path more, boolean others, List<String> left, List<String> top, String mods, String note, String settings) {
    }

    /** Steps of the start that can run while the window is already there. The game's own calls to them then only wait. */
    public interface Work {
        void run() throws Throwable;
    }

    private static final float FADE = 250;
    private static final long REST = 200_000L, LISTEN = 8_000_000L;
    private static volatile Start now;
    /** Only bound on the thread compiling the three early window pipelines. */
    public static final ScopedValue<GpuDevice> COMPILING = ScopedValue.newInstance();
    /** Whether the game's window is minimized; the game's own answer once it is there. */
    public static BooleanSupplier minimized;

    private final Plan plan;
    /** Where the first window belongs to a copy of this class that lives before the game's classes, that one answers here. Null elsewhere. */
    private final Function<String, Object> room;
    private final Map<String, String> args = new HashMap<>();
    private final StartFiles files;
    private final StartMemory memory;
    private final StartTitle.Kind kind;
    /** Next to other mods: where the titles of the last starts lie. Null: nothing of the title is shown before the game. */
    private final StartShot.Shelf shelf;
    private CompletableFuture<StartTitle> shotMade;
    /** The window there is no title for. */
    private String missing = "";
    /** For the game, which takes the next picture of its title (TitleShots): the game's folder and what the picture depends on. Null: none is wanted. */
    static volatile Path shots;
    static volatile String shotsFor;
    private final boolean still, vsync, cursors;
    private final int guiScale;
    private final float speed;
    private final ExecutorService readers = Executors.newFixedThreadPool(Math.clamp(Runtime.getRuntime().availableProcessors() - 1, 2, 7), r -> {
        Thread t = new Thread(r, "Antimatter start");
        t.setDaemon(true);
        return t;
    });

    private GpuBackend backend;
    /** What the window could not be made with. */
    private final java.util.Set<Class<?>> failed = new java.util.HashSet<>();
    private GpuDevice device;
    private GpuSurface surface;
    private GpuSurface.Configuration config;
    private boolean taken, small;
    private long window;
    private Window opened;
    private final StartFull full;
    /** The game's own option, once the game has read its options (StartHand). Before that options.txt is written, where the game finds it. */
    static volatile java.util.function.Consumer<Boolean> gameFull;
    private StartTitle title;
    private StartPainter painter;
    private final StartQuads quads = new StartQuads();
    private long interval = 16_600_000L, next, first, fadeFrom, hand;
    private String pressed;
    private boolean splashUsed, pointing;
    private float spin;
    private int width, height, scale = 1, frames;
    private double mouseX = -1, mouseY = -1;
    /** The mouse in the window's own units, and the window's size in them. */
    private double pointX = -1, pointY = -1;
    private int windowWidth, windowHeight;
    /** The menus behind the title's buttons, as soon as they are read. */
    private CompletableFuture<Menus> menusMade;
    private Menus menus;
    private String language;
    private CompletableFuture<StartTitle> remade;

    private Start(Plan p, Function<String, Object> room) {
        plan = p;
        this.room = room;
        String[] a = p.args;
        for (int i = 0; i < a.length; i++) if (a[i].startsWith("--")) args.put(a[i].substring(2), i + 1 < a.length && !a[i + 1].startsWith("--") ? a[++i] : "");
        files = new StartFiles(p.game, path("resourcePackDir", p.game.resolve("resourcepacks")), path("assetsDir", p.game.resolve("assets")), args.getOrDefault("assetIndex", ""), p.more);
        memory = new StartMemory(p.config);
        full = new StartFull(files);
        boolean first = files.on("onboardAccessibility", true), into = args.keySet().stream().anyMatch(k -> k.startsWith("quickPlay") && !k.equals("quickPlayPath"));
        kind = p.others || first && !menusOn(p.config) || into || args.containsKey("demo") || args.containsKey("offlineDeveloperMode") ? own(p.config) ? StartTitle.Kind.LOADING : StartTitle.Kind.LOGO : StartTitle.Kind.TITLE;
        boolean like = p.others && !first && !into && !args.containsKey("demo") && !args.containsKey("offlineDeveloperMode");
        shots = like ? p.game : null;
        shotsFor = like ? p.minecraft + "\n" + p.antimatter + "\n" + args.getOrDefault("username", "") + "\n" + args.containsKey("disableMultiplayer") + "\n" + StartShot.mods(p.game.resolve("mods")) : null;
        shelf = like ? StartShot.Shelf.of(p.game, shotsFor) : null;
        still = first;
        vsync = files.on("enableVsync", true);
        cursors = files.on("allowCursorChanges", true);
        guiScale = files.number("guiScale", 0);
        float s = 1;
        try {
            s = Float.parseFloat(files.option("panoramaScrollSpeed", "1.0"));
        } catch (NumberFormatException keep) {
            // the usual speed
        }
        speed = s;
        if (p.settings != null) memory.set("settings", p.settings);
        may = room != null || memory.begin(p.minecraft + " " + p.antimatter + " " + files.option("lang", "") + " " + files.option("resourcePacks", "").hashCode() + (p.mods == null ? "" : " " + p.left));
    }

    private final boolean may;

    private Path path(String key, Path def) {
        String v = args.get(key);
        return v == null || v.isEmpty() ? def : Path.of(v);
    }

    private static int number(String s, int def) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return def;
        }
    }

    // ---- before the game

    /** Opens the window with the title and keeps it alive until the given work is done. Returns when the game can go on. */
    public static void begin(Plan plan, List<Work> work) {
        List<CompletableFuture<Void>> running = new ArrayList<>();
        StartAhead.place();
        // the longest one first, it needs nothing of what the window needs; the others when the libraries' core is ready
        for (int i = 0; i < work.size(); i++) {
            if (i == 1) StartAhead.core();
            running.add(ahead(work.get(i)));
        }
        if (open(plan)) try {
            while (!running.stream().allMatch(CompletableFuture::isDone)) if (!now.frame()) Thread.sleep(1);
        } catch (Throwable t) {
            stop(t);
        }
        for (CompletableFuture<Void> f : running) f.join();
        StartLog.log("work ahead is done");
    }

    /** Opens the window with the title. False: there is none, the start goes on as usual. */
    public static boolean open(Plan plan) {
        try {
            StartAhead.place();
            StartAhead.core();
            if (Start.class.getClassLoader().getClass().getName().equals("rip.antimatter.fabric.EarlyRoom")) apart();
            Start s = new Start(plan, null);
            if (!s.may) return false;
            now = s;
            s.pictures(null);
            s.open();
            return true;
        } catch (Throwable t) {
            fail(t);
            return false;
        }
    }

    /** The copy in a loader of its own runs before Minecraft has loaded its libraries, and its classes of the game have no patches of ours. */
    private static void apart() throws ReflectiveOperationException {
        var vk = com.mojang.blaze3d.platform.NativeLibrariesBootstrap.class.getDeclaredField("vulkanLoaderAvailable");
        vk.setAccessible(true);
        vk.setBoolean(null, StartAhead.vulkan());
        net.minecraft.SharedConstants.tryDetectVersion();
        StartPainter.isolated = true;
    }

    private static final java.util.concurrent.ConcurrentLinkedQueue<Throwable> FAILED = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private static volatile boolean ahead;

    private static CompletableFuture<Void> ahead(Work w) {
        ahead = true;
        CompletableFuture<Void> f = new CompletableFuture<>();
        Thread t = new Thread(() -> {
            try {
                w.run();
            } catch (Throwable e) {
                FAILED.add(e);
            } finally {
                f.complete(null);
            }
        }, "Antimatter ahead");
        t.setDaemon(true);
        t.start();
        return f;
    }

    /** True when the steps before the window ran ahead: the game need not do them again. An error in them comes out here, where the game expects it. */
    public static boolean ranAhead() {
        Throwable t = FAILED.poll();
        if (t != null) StartLog.<RuntimeException>raise(t);
        return ahead;
    }

    /** Runs a long step of the game on another core while the picture goes on. Without a window it just runs. */
    public static void beside(Work w) {
        Start s = now;
        if (s == null || s.room != null) {
            try {
                w.run();
            } catch (Throwable t) {
                StartLog.<RuntimeException>raise(t);
            }
            return;
        }
        Throwable[] error = {null};
        Thread t = Thread.ofPlatform().daemon().name("Antimatter ahead").start(() -> {
            try {
                w.run();
            } catch (Throwable e) {
                error[0] = e;
            }
        });
        try {
            while (t.isAlive()) {
                pump();
                t.join(1);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (error[0] != null) StartLog.<RuntimeException>raise(error[0]);
    }

    private CompletableFuture<StartTitle> made;
    private CompletableFuture<ByteBuffer> walls;
    private final int[][] sizes = new int[6][2];

    private String splash;

    /** Reads everything the picture is made of, on other cores. */
    private void pictures(String splash) {
        this.splash = splash;
        made = title(splash);
        if (shelf != null) shotMade = read(() -> shot(shelf.newest(), splash));
        if ((kind == StartTitle.Kind.TITLE || shelf != null && shelf.any()) && menusOn(plan.config)) menusMade = read(() -> Menus.load(files::asset, files::all, plan.game, StartLog::log));
        String[] faces = {"1", "3", "5", "4", "0", "2"};
        List<CompletableFuture<ByteBuffer>> six = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            int n = i;
            six.add(read(() -> {
                byte[] b = files.asset("minecraft/textures/gui/title/background/panorama_" + faces[n] + ".png");
                if (b == null) throw new IOException("the panorama is missing");
                return StartAtlas.png(b, sizes[n]);
            }));
        }
        walls = CompletableFuture.allOf(six.toArray(new CompletableFuture[0])).thenApplyAsync(v -> {
            int s = sizes[0][0];
            ByteBuffer all = MemoryUtil.memAlloc(s * s * 24);
            boolean fits = true;
            for (int i = 0; i < 6; i++) {
                ByteBuffer w = six.get(i).join();
                if (fits &= sizes[i][0] == s && sizes[i][1] == s) for (int y = 0; y < s; y++)   // upside down, as a cube map wants them
                    MemoryUtil.memCopy(MemoryUtil.memAddress(w) + (long) (s - 1 - y) * s * 4, MemoryUtil.memAddress(all) + ((long) i * s + y) * s * 4, s * 4L);
                STBImage.stbi_image_free(w);
            }
            if (!fits) throw new IllegalStateException("the panorama's pictures differ in size");
            return all;
        }, readers);
    }

    private CompletableFuture<StartTitle> title(String splash) {
        return read(() -> title(kind, splash, null));
    }

    private StartTitle title(StartTitle.Kind kind, String splash, StartShot shot) throws IOException {
        StartTitle.Extra e = new StartTitle.Extra(memory.lines("left", plan.left), memory.lines("right", List.of()), memory.lines("top", plan.top), plan.mods, "Mods", plan.note);
        StartTitle t = new StartTitle(files, kind, e, !args.containsKey("disableMultiplayer"), splash, shot);
        t.lay(320, 240);
        t.touch(new StartQuads());
        t.atlas.finish(8192);
        return t;
    }

    /** The title of the last start. Null: there is none, or it cannot be shown. */
    private StartTitle shot(StartShot s, String splash) {
        try {
            return s == null ? null : title(StartTitle.Kind.SHOT, splash, s);
        } catch (IOException | RuntimeException e) {
            StartLog.log("the title of the last start is not shown: " + e);
            return null;
        }
    }

    /** Before the first picture: the title of the last start when there is one for this window. */
    private void last(String splash) throws Exception {
        if (shelf == null) return;
        StartTitle t = shotMade.get();
        size();
        if (t == null || !t.shot.fits(width, height, scale)) {
            if (t != null) t.atlas.free();
            t = shot(shelf.take(width, height, scale), splash);
        }
        StartLog.log(t == null ? "no title of the last start for " + width + "x" + height + ", scale " + scale : "the title of the last start, " + t.shot.pieces.size() + " pieces, " + t.shot.spots.size() + " buttons");
        if (t == null) {
            missing = width + "x" + height + "@" + scale;
            return;
        }
        title.atlas.free();
        title = t;
    }

    /** The window has another size now: the title that belongs to it, or the loading screen until the game is there. */
    private void fitting() {
        if (shelf == null || remade != null || fadeFrom != 0 || title.shot == null && !shelf.any()) return;
        int w = width, h = height, s = scale;
        String size = w + "x" + h + "@" + s;
        if (title.shot != null ? title.shot.fits(w, h, s) : missing.equals(size)) return;
        missing = size;
        String splash = title.splash;
        remade = read(() -> {
            StartTitle t = shot(shelf.take(w, h, s), splash);
            return t != null ? t : title(kind, splash, null);
        });
    }

    /** boot.instantNav in Antimatter's settings, asked before anything else of Antimatter runs. */
    private static boolean menusOn(Path config) {
        return Boolean.parseBoolean(setting(config, "boot.instantNav", "true"));
    }

    /** Whether the player has Antimatter's loading screen. */
    private static boolean own(Path config) {
        rip.antimatter.early.Tint.saved(setting(config, rip.antimatter.early.Tint.KEY, ""));
        return !"minecraft".equalsIgnoreCase(setting(config, VideoPages.LOADING, "antimatter"));
    }

    private static String setting(Path config, String key, String otherwise) {
        java.util.Properties p = new java.util.Properties();
        try (java.io.Reader r = java.nio.file.Files.newBufferedReader(config.resolve("antimatter.properties"))) {
            p.load(r);
        } catch (IOException | IllegalArgumentException none) {
            // as it comes
        }
        return p.getProperty(key, otherwise).trim();
    }

    /** The painter for this device, with the first picture drawn but not shown: whatever a first frame has to set up is done then. */
    private void ready() throws Exception {
        title = made.get();
        last(splash);
        ByteBuffer r = walls.get();
        StartLog.log("pictures read");
        painter = new StartPainter(device, title.atlas, r, sizes[0][0]);
        MemoryUtil.memFree(r);
        title.atlas.free();
        size();
        paint();
        device.createCommandEncoder().submit();
    }

    private void open() throws Exception {
        List<CompletableFuture<byte[]>> icons = new ArrayList<>();
        for (String s : new String[]{"256x256", "128x128", "48x48", "32x32", "16x16"}) icons.add(read(() -> files.asset("icons/icon_" + s + ".png")));

        backend();
        makeWindow();
        icon(icons);
        surface = device.createSurface(window, () -> {
            BooleanSupplier m = minimized;
            return m != null && m.getAsBoolean();
        });
        StartLog.log("window made");
        ready();
        configure();
        StartLog.log("first picture ready");
        // With X11 a window is there, black, before it has a picture. Making it transparent for that moment is no way out: gamescope leaves such a window
        // out and does not notice when it can be seen again. So nothing stands between showing it and the first picture.
        SDLVideo.SDL_ShowWindow(window);
        for (int i = 0; i < 20; i++) {
            next = 0;
            if (frame()) break;
            Thread.sleep(1);
        }
        SDLEvents.SDL_PumpEvents();
        if (!(backend instanceof VulkanBackend)) {
            context = SDLVideo.SDL_GL_GetCurrentContext();
            contextOn = SDLVideo.SDL_GL_GetCurrentWindow();
        }
        StartLog.log("window shown " + width + "x" + height + ", scale " + scale + ", " + backend.getName());
    }

    private <T> CompletableFuture<T> read(java.util.concurrent.Callable<T> c) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return c.call();
            } catch (Exception e) {
                throw new java.util.concurrent.CompletionException(e);
            }
        }, readers);
    }

    /** SDL as the game starts it (it does so again later, which changes nothing), then the first kind of graphics that works, in the game's order. */
    private void backend() throws Exception {
        RenderSystem.initRenderThread();
        SDLInit.SDL_SetAppMetadataProperty("SDL.app.metadata.name", "Minecraft");
        SDLInit.SDL_SetAppMetadataProperty("SDL.app.metadata.identifier", "com.mojang.minecraft");
        SDLInit.SDL_SetAppMetadataProperty("SDL.app.metadata.type", "game");
        SDLHints.SDL_SetHint("SDL_NO_SIGNAL_HANDLERS", "1");
        SDLHints.SDL_SetHint("SDL_QUIT_ON_LAST_WINDOW_CLOSE", "0");
        SDLHints.SDL_SetHint("SDL_MOUSE_FOCUS_CLICKTHROUGH", "1");
        SDLHints.SDL_SetHint("SDL_ENABLE_SCREEN_KEYBOARD", "0");
        SDLHints.SDL_SetHint("SDL_IME_IMPLEMENTED_UI", "composition");
        if (!SDLInit.SDL_Init(SDLInit.SDL_INIT_VIDEO)) throw new IOException("no window system");
        StartLog.log("window system ready");
        boolean first = files.vulkan(args.get("graphicsBackend"));
        StartAhead.settled();
        // The Vulkan instance names the game version. With other mods the game has not read it yet.
        if (plan.others) net.minecraft.SharedConstants.tryDetectVersion();
        GpuBackend gl = new GlBackend(), vulkan = new VulkanBackend();
        BackendCreationException last = null;
        for (GpuBackend b : first ? new GpuBackend[]{vulkan, gl} : new GpuBackend[]{gl, vulkan}) {
            boolean loaded = false;
            try {
                b.loadLibrary();
                loaded = true;
                device = b.createDevice(new GpuDebugOptions(files.number("glDebugVerbosity", 1), false, false, args.containsKey("vulkanValidation")));
                backend = b;
                StartLog.log("graphics ready: " + b.getName());
                Menus.vendor = device.getDeviceInfo().vendorName();
                Menus.renderer = device.getDeviceInfo().name();
                return;
            } catch (BackendCreationException e) {
                last = e;
                failed.add(b.getClass());
                if (loaded) b.unloadLibrary();
            }
        }
        throw last;
    }

    /** The game's own window class makes the window, so size, place and every kind of full screen are what the game would do. */
    private void makeWindow() throws ReflectiveOperationException {
        int w = number(args.get("width"), 854), h = number(args.get("height"), 480);
        if (files.number("overrideWidth", 0) > 0 && files.number("overrideHeight", 0) > 0) {
            w = files.number("overrideWidth", 0);
            h = files.number("overrideHeight", 0);
        }
        boolean full = (args.containsKey("fullscreen") || files.on("fullscreen", false)) && files.on("startedCleanly", true);
        DisplayData d = new DisplayData(w, h, some("fullscreenWidth"), some("fullscreenHeight"), full);
        String mode = files.option("fullscreenResolution", "");
        opened = new Window(new WindowEventHandler() {
            @Override
            public void framebufferSizeChanged() {
            }

            @Override
            public void resizeGui() {
            }

            @Override
            public void cursorEntered() {
            }

            @Override
            public void fullscreenStateChanged(boolean fullscreen) {
            }
        }, d, mode.isEmpty() ? null : mode, files.on("exclusiveFullscreen", false), name(), new MonitorManager(), backend, device.getDeviceInfo().limits().maxTextureSizeForFormat(GpuFormat.RGBA8_UNORM));
        window = opened.handle();
        this.full.window(opened);
        SDL_DisplayMode m = SDLVideo.SDL_GetDesktopDisplayMode(SDLVideo.SDL_GetDisplayForWindow(window));
        if (m != null && m.refresh_rate() > 20) interval = (long) (1e9 / Math.min(m.refresh_rate(), 240));
    }

    private OptionalInt some(String key) {
        int n = number(args.get(key), 0);
        return n > 0 ? OptionalInt.of(n) : OptionalInt.empty();
    }

    /** The title of the window in the task bar: the game's own from the start. */
    private String name() {
        return "Minecraft* " + plan.minecraft;
    }

    private void icon(List<CompletableFuture<byte[]>> files) {
        SDL_Surface main = null;
        List<ByteBuffer> used = new ArrayList<>();
        try {
            for (CompletableFuture<byte[]> f : files) {
                byte[] b = f.get();
                if (b == null) continue;
                int[] s = new int[2];
                ByteBuffer px = StartAtlas.png(b, s);
                used.add(px);
                SDL_Surface i = SDLSurface.SDL_CreateSurfaceFrom(s[0], s[1], 376840196, px, s[0] * 4);
                if (i == null) continue;
                if (main == null) main = i;
                else {
                    SDLSurface.SDL_AddSurfaceAlternateImage(main, i);
                    SDLSurface.SDL_DestroySurface(i);
                }
            }
            if (main != null) SDLVideo.SDL_SetWindowIcon(window, main);
        } catch (Exception e) {
            StartLog.log("no icon yet: " + e);
        } finally {
            if (main != null) SDLSurface.SDL_DestroySurface(main);
            used.forEach(STBImage::stbi_image_free);
        }
    }

    // ---- the picture

    private boolean size() {
        try (MemoryStack st = MemoryStack.stackPush()) {
            IntBuffer w = st.mallocInt(1), h = st.mallocInt(1);
            if (!SDLVideo.SDL_GetWindowSizeInPixels(window, w, h) || w.get(0) <= 0 || h.get(0) <= 0) return false;
            boolean same = width == w.get(0) && height == h.get(0);
            width = w.get(0);
            height = h.get(0);
            int s = 1;
            while (s != guiScale && s < width && s < height && width / (s + 1) >= 320 && height / (s + 1) >= 240) s++;
            if (files.on("forceUnicodeFont", false) && s % 2 != 0) s++;
            if (menus != null) s = menus.scale(width, height);   // the player may have changed it there
            scale = s;
            if (title != null) title.lay((int) Math.ceil((double) width / s), (int) Math.ceil((double) height / s));
            return !same;
        }
    }

    private void configure() throws SurfaceException {
        config = new GpuSurface.Configuration(width, height, GpuSurface.PresentMode.getSupportedVsyncMode(surface.supportedPresentModes(), vsync));
        surface.configure(config);
    }

    private long clock() {
        return SDLTimer.SDL_GetTicksNS() / 1_000_000L;
    }

    private void paint() throws Exception {
        long t = System.nanoTime();
        if (first == 0) first = t;
        spin = still && (menus == null || menus.welcoming()) ? 0 : (float) ((t - first) / 1e9 * 2 * speed % 360);
        if (menus()) {
            var g = menus.draw(width, height, windowWidth, windowHeight, pointX, pointY, spin, share(t));
            if (g != null) {
                painter.menu(width, height, g);
                return;
            }
        }
        renew();
        picture();
        painter.draw(width, height, scale, -spin, quads);
    }

    private void picture() throws IOException {
        if (title.kind == StartTitle.Kind.LOADING) title.loading(quads, width, height, scale, fadeFrom != 0 ? 1 : share(System.nanoTime()), files.on("hideLightningFlashes", false));
        else title.draw(quads, mouseX, mouseY, clock());
    }

    /** How far the loading is, from 0 to 1: a guess until the game counts itself. */
    private float share(long t) {
        double before = (hand == 0 ? t - first : hand - first) / 1e9;
        float f = (float) (before / (before + 6));
        return shared = Math.max(shared, hand == 0 ? f : f + (1 - f) * progress);
    }

    private float shared;
    /** What the game says about its loading (StartHand). */
    static volatile float progress;

    /** Whether a menu is open. Opens the one whose button was pressed, and makes the title again when its language has changed. */
    private boolean menus() throws Exception {
        if (menus == null) {
            if (menusMade == null || !still && !menusMade.isDone()) return false;
            try {
                menus = menusMade.get();
                if (still) {
                    menus.size(width, height);
                    menus.welcome();
                }
                language = menus.language();
                menus.follow(full.on(), false);   // the key may have been pressed while they were read
                StartLog.log("menus ready");
            } catch (java.util.concurrent.ExecutionException e) {
                StartLog.log("no menus before the game: " + e.getCause());
                menusMade = null;
                return false;
            }
        }
        menus.size(width, height);
        if (pressed != null && menus.open(pressed)) pressed = title.pressed = null;
        if (menus.open()) return true;
        if (remade == null && !menus.language().equals(language)) {
            files.set("lang", language = menus.language());
            if (title.shot == null) remade = title(title.splash);   // the title of the last start stays in its language until the game is there
        }
        return false;
    }

    /** Puts up the title that was made again, as soon as it is ready. */
    private void renew() throws Exception {
        fitting();
        if (remade != null && remade.isDone()) {
            title = remade.get();
            remade = null;
            painter.sheet(title.atlas);
            title.atlas.free();
            title.pressed = pressed;
            title.lay((int) Math.ceil((double) width / scale), (int) Math.ceil((double) height / scale));
        }
    }

    /** Draws a frame when one is due. False: nothing to do yet. */
    private boolean frame() throws Exception {
        long t = System.nanoTime();
        // Keys and clicks are heard between two pictures too, and what they change is shown at once: after a slow picture the next one can be far away.
        boolean due = t >= next;
        if (!due && (hand != 0 || silent || known || t - heard < LISTEN)) return false;
        if (!silent) {
            if (hand == 0 && !known) {   // later the game reads its events itself
                input();
                wishes();
            } else mouse();
            if (!due && !touched) return false;
            touched = false;
            typing(menus != null && menus.typing());
        }
        if (!silent) small = (SDLVideo.SDL_GetWindowFlags(window) & SDLVideo.SDL_WINDOW_MINIMIZED) != 0;
        if (small) {
            next = t + 50_000_000L;
            return false;
        }
        if (!silent && size() || surface.isSuboptimal() || config == null) try {
            configure();
        } catch (SurfaceException e) {   // the window changes just now
            config = null;
            next = t + 5_000_000L;
            return false;
        }
        paint();
        CommandEncoder e = device.createCommandEncoder();
        try {
            surface.acquireNextTexture();
        } catch (SurfaceException x) {
            config = null;
            e.submit();
            next = t + 5_000_000L;
            return false;
        }
        surface.blitFromTexture(e, painter.picture());
        e.submit();
        surface.present();
        frames++;
        long done = System.nanoTime(), cost = done - t;
        // a slow frame (drawn by the processor, or a window nobody can see, where the system makes us wait) must not hold up the loading: at most a third of the time goes into pictures then
        next = cost > 2 * interval ? done + Math.min(2 * cost, 500_000_000L) : t + interval - REST;
        return true;
    }

    // ---- mouse

    private void mouse() {
        if (SDLMouse.SDL_GetMouseFocus() != window) {
            mouseX = mouseY = pointX = pointY = -1;
            return;
        }
        try (MemoryStack st = MemoryStack.stackPush()) {
            FloatBuffer x = st.mallocFloat(1), y = st.mallocFloat(1);
            SDLMouse.SDL_GetMouseState(x, y);
            place(x.get(0), y.get(0));
        }
        boolean over = menus != null && menus.open() ? menus.pointing() : title.at((int) mouseX, (int) mouseY) != null;
        if (over != pointing && cursors) {
            pointing = over;
            SDLMouse.SDL_SetCursor(over ? hand() : SDLMouse.SDL_GetDefaultCursor());
        }
    }

    private long handCursor;

    private long hand() {
        if (handCursor == 0) handCursor = SDLMouse.SDL_CreateSystemCursor(SDLMouse.SDL_SYSTEM_CURSOR_POINTER);
        return handCursor != 0 ? handCursor : SDLMouse.SDL_GetDefaultCursor();
    }

    private void place(double x, double y) {
        try (MemoryStack st = MemoryStack.stackPush()) {
            IntBuffer w = st.mallocInt(1), h = st.mallocInt(1);
            if (!SDLVideo.SDL_GetWindowSize(window, w, h) || w.get(0) <= 0 || h.get(0) <= 0) return;
            pointX = x;
            pointY = y;
            windowWidth = w.get(0);
            windowHeight = h.get(0);
            mouseX = x * Math.ceil((double) width / scale) / w.get(0);
            mouseY = y * Math.ceil((double) height / scale) / h.get(0);
        }
    }

    /** Mouse and keys are for this picture; everything about the window stays in the queue for the game. */
    private void input() {
        hear();
        SDLEvents.SDL_PumpEvents();
        if (SDLEvents.SDL_HasEvent(SDLEvents.SDL_EVENT_WINDOW_CLOSE_REQUESTED) || SDLEvents.SDL_HasEvent(SDLEvents.SDL_EVENT_QUIT)) quit();
        try (MemoryStack st = MemoryStack.stackPush()) {
            SDL_Event.Buffer b = SDL_Event.malloc(16, st);
            for (int n; (n = SDLEvents.SDL_PeepEvents(b, SDLEvents.SDL_GETEVENT, 768, 1151)) > 0; ) {
                for (int i = 0; i < n; i++) {
                    SDL_Event e = b.get(i);
                    touched |= e.type() != SDLEvents.SDL_EVENT_MOUSE_MOTION;
                    switch (e.type()) {
                        case SDLEvents.SDL_EVENT_MOUSE_BUTTON_DOWN, SDLEvents.SDL_EVENT_MOUSE_BUTTON_UP -> button(e.button().button(), e.type() == SDLEvents.SDL_EVENT_MOUSE_BUTTON_DOWN, e.button().x(), e.button().y());
                        case SDLEvents.SDL_EVENT_MOUSE_WHEEL -> wheel(e.wheel().y());
                        case SDLEvents.SDL_EVENT_KEY_DOWN -> {
                            if (!full.key(e.key().scancode())) key(e.key().scancode());
                            else if (!e.key().repeat()) full(!full.on());
                        }
                        case SDLEvents.SDL_EVENT_TEXT_INPUT -> text(e.text().textString());
                        default -> {
                        }
                    }
                }
                if (n < 16) break;
            }
        }
        mouse();
    }

    /** The longest time in which nobody listened to the mouse: that long a click could have waited. For the log. */
    private long heard, deaf, deafAt;
    /** A key, a click or a turn of the wheel since the last picture. */
    private boolean touched;

    private void hear() {
        long t = System.nanoTime();
        if (heard != 0 && t - heard > deaf) {
            deaf = t - heard;
            deafAt = heard;
        }
        heard = t;
    }

    private String waited() {
        return ", a click waited " + deaf / 1_000_000 + " ms at most (" + (first == 0 ? 0 : (deafAt - first) / 1_000_000) + " ms after the first picture)";
    }

    private void button(int button, boolean down, double x, double y) {
        if (hand == 0 && full.mouse(button)) {
            if (down) full(!full.on());
            return;
        }
        place(x, y);
        if (menus != null && menus.open()) {
            menus.cursor(x, y, windowWidth, windowHeight);
            menus.button(button, down);
            return;
        }
        StartTitle.Spot s = down && button == 1 ? title.pressed(mouseX, mouseY) : null;
        if (s == null) return;
        StartLog.log("pressed " + s.id());
        Menus.click();
        if (s.id().equals("menu.quit") && hand == 0) quit();   // later StartHand sees it
        pressed = title.pressed = s.id();
    }

    /** Full screen or a window, now. */
    private void full(boolean on) {
        java.util.function.Consumer<Boolean> game = gameFull;
        if (game != null) game.accept(on);
        if (!full.set(on) && game != null) game.accept(full.on());
        if (menus != null) menus.follow(full.on(), game == null);
        else if (game == null) Menus.write(plan.game, full.on());
    }

    /** What was switched in the early Video Settings. */
    private void wishes() {
        Boolean exclusive = Menus.wish("exclusiveFullscreen"), on = Menus.wish("fullscreen");
        if (exclusive != null) full.exclusive(exclusive);
        if (on != null) full(on);
        full.settle();
    }

    /** The game's window object, just made for this window: it is asked from now on. */
    static void window(Window w) {
        Start s = now;
        if (s != null) try {
            s.full.window(w);
        } catch (ReflectiveOperationException e) {
            StartLog.log("full screen: " + e);
        }
    }

    /** While the game loads it switches by itself, with its own option: the menus show it. */
    static void follow(boolean on) {
        Start s = now;
        if (s == null) return;
        if (s.shownFull != on) s.next = 0;   // the picture for the new size, now
        s.shownFull = on;
        if (s.menus != null) s.menus.follow(on, false);
    }

    private void wheel(double lines) {
        if (menus == null || !menus.open()) return;
        menus.cursor(pointX, pointY, windowWidth, windowHeight);
        menus.scroll(lines);
    }

    private boolean key(int place) {
        if (menus == null || !menus.open()) return false;
        menus.key(place);
        return true;
    }

    private boolean text(String s) {
        if (menus == null || !menus.open()) return false;
        if (s != null) menus.text(s);
        return true;
    }

    /** Letters come from the system only while a text field wants them. */
    private void typing(boolean on) {
        if (on == typing) return;
        typing = on;
        if (on) SDLKeyboard.SDL_StartTextInput(window);
        else SDLKeyboard.SDL_StopTextInput(window);
    }

    private boolean typing, shownFull;

    private boolean closing;

    /** What to do for the game until the given time (System.nanoTime) when the next picture is due. Set by whoever loads (boot/FirstLoad); null: wait a little. */
    public static volatile java.util.function.LongPredicate idle;

    /** The player closes the game before it is there. */
    private void quit() {
        SDLVideo.SDL_HideWindow(window);
        if (closing) return;
        closing = true;
        StartLog.log("closed by the player");
        memory.done(true);
        if (plan.others) return;   // another mod may be writing a file: the game finds the close request by itself and ends in its own way
        if (taken) StartHand.closeCleanly();
        Runtime.getRuntime().halt(0);
    }

    // ---- the game takes over (called by the patches in mixin/instant)

    /** Before the game does its first own work with the window system: from here on only the main thread touches the window. */
    public static void awake() {
        Start s = now;
        if (s == null || s.room == null || s.woken) return;
        s.woken = true;
        try {
            s.room.apply("awake");
        } catch (Throwable t) {
            stop(t);
        }
    }

    private boolean woken;

    /** Between two steps of the game's own preparation: the picture goes on. */
    public static void pump() {
        Start s = now;
        if (s == null || s.hand != 0) return;
        awake();
        try {
            if (s.room != null && s.surface == null) s.room.apply("tick");
            else s.frame();
        } catch (Throwable t) {
            stop(t);
        }
    }

    /** Keys and clicks that wait, now, without a picture: the game is about to throw them away. */
    public static void listen() {
        Start s = now;
        if (s == null || s.hand != 0 || s.room != null && s.surface == null) return;
        try {
            s.input();
            s.wishes();
        } catch (Throwable t) {
            stop(t);
        }
    }

    /** The backends the game tries, with ours in the place of its own. */
    public static GpuBackend[] backends(GpuBackend[] own) {
        Start s = now;
        if (s != null && s.room == null && s.backend != null) for (GpuBackend b : own) {
            if (s.failed.contains(b.getClass())) continue;   // it fails for the game too
            if (b.getClass() == s.backend.getClass()) break;
            // The game draws with something else. It may look at Vulkan next, only to see whether it is there, and after that a window that draws with it can no longer even be closed.
            fail(new IllegalStateException("the game draws with " + b.getName()));
            return own;
        }
        if (s != null && s.backend != null) for (int i = 0; i < own.length; i++) if (own[i].getClass() == s.backend.getClass()) own[i] = s.backend;
        return own;
    }

    /** The device for this backend: ours when there is one, else the game makes its own. */
    public static GpuDevice device(GpuBackend b, Supplier<GpuDevice> own) {
        Start s = now;
        if (s == null || s.room == null && b != s.backend) return own.get();
        if (s.room == null) {
            s.taken = true;
            StartLog.log("the game takes the device");
            return s.device;
        }
        if (!b.getName().equals(s.room.apply("backend"))) {   // the window was made for another kind of graphics
            s.room.apply("close");
            now = null;
            return own.get();
        }
        s.device = own.get();   // the first copy draws on meanwhile
        Menus.vendor = s.device.getDeviceInfo().vendorName();
        Menus.renderer = s.device.getDeviceInfo().name();
        s.backend = b;
        s.taken = true;
        StartLog.log("the game has its device");
        return s.device;
    }

    /** The open window when the game wants to make one with our backend, else 0. */
    public static long window(GpuBackend b) {
        Start s = now;
        return s != null && s.taken && b == s.backend ? s.window : 0;
    }

    /** The surface of our window; the game's own for any other. */
    public static GpuSurface surface(long window, boolean dxgi, Supplier<GpuSurface> own) {
        Start s = now;
        if (s == null || !s.taken || window != s.window || s.room == null && dxgi != false) return own.get();
        if (s.room == null) return s.surface;
        boolean left = false;
        try {
            s.ready();
            Object[] state = (Object[]) s.room.apply("leave");
            left = true;
            s.first = (Long) state[0];
            s.pressed = (String) state[1];
            s.interval = (Long) state[2];
            if (s.menusMade != null && state[3] != null) {
                Menus m = s.menusMade.get();
                m.size((Integer) state[4], (Integer) state[5]);
                m.restore((Object[]) state[3]);
            }
            long t = System.nanoTime();
            s.surface = own.get();
            for (int i = 0; i < 20; i++) {
                s.next = 0;
                if (s.frame()) break;
                Thread.sleep(1);
            }
            StartLog.log("the window was without a picture for " + (System.nanoTime() - t) / 1_000_000 + " ms");
            s.room.apply("after");
            early("window").set(null, s.window);
            early("tick").set(null, (Runnable) Start::pump);
            StartLog.log("the game's own device draws the picture");
        } catch (Throwable t) {
            if (!left) s.room.apply("leave");
            s.room.apply("after");
            stop(t);
            if (s.surface == null) s.surface = own.get();
        }
        return s.surface;
    }

    /** What the game's window object must know of the window it was given: its private numbers by name. */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> geometry(long window) {
        Start s = now;
        if (s == null || !s.taken || window != s.window) return null;
        return s.room != null ? (Map<String, Object>) s.room.apply("geometry") : s.numbers();
    }

    private Map<String, Object> numbers() {
        Map<String, Object> m = new HashMap<>();
        try {
            for (String n : new String[]{"x", "y", "width", "height", "windowedX", "windowedY", "windowedWidth", "windowedHeight", "fullscreen", "fullscreenRequested", "borderlessFullscreen", "exclusiveFullscreen"}) m.put(n, full.get(n));
            m.put("fullscreen", (Boolean) m.get("borderlessFullscreen") || (SDLVideo.SDL_GetWindowFlags(window) & SDLVideo.SDL_WINDOW_FULLSCREEN) != 0);   // it became so when it was shown
        } catch (ReflectiveOperationException e) {
            return null;
        }
        return m;
    }

    // ---- NeoForge, and Fabric next to mods with patches of their own: one copy of this class before the game's classes, one among them

    /** Set by the first copy's class (neo/early/EarlyWindow, fabric/EarlyRoom), found by its name: the other editions do not have it. */
    private static java.lang.reflect.Field early(String name) throws ReflectiveOperationException {
        ClassLoader own = Start.class.getClassLoader();
        try {
            return Class.forName("rip.antimatter.neo.early.EarlyWindow", true, own).getField(name);
        } catch (ClassNotFoundException fabric) {
            return Class.forName("rip.antimatter.fabric.EarlyRoom", true, own).getField(name);
        }
    }

    /** The copy among the game's classes follows the one that opened the window, if there is one. */
    @SuppressWarnings("unchecked")
    public static void follow() {
        Function<String, Object> room;
        try {
            room = now != null ? null : (Function<String, Object>) early("room").get(null);
        } catch (ReflectiveOperationException | LinkageError none) {
            return;
        }
        if (room == null) return;
        try {
            if (!(room.apply("window") instanceof Long w) || w == 0) return;
            Object[] p = (Object[]) room.apply("plan");
            Start s = new Start(new Plan((String[]) p[0], (Path) p[1], (Path) p[2], (String) p[3], (String) p[4], (Path) p[5], (Boolean) p[6], (List<String>) p[7], (List<String>) p[8], (String) p[9], (String) p[10], null), room);
            s.window = w;
            now = s;
            s.pictures((String) room.apply("splash"));
        } catch (Throwable t) {
            now = null;
            StartLog.log("the first window is not followed: " + t);
        }
    }

    /** What was said so far, by the first copy too. */
    @SuppressWarnings("unchecked")
    static List<String> story() {
        List<String> all = new ArrayList<>();
        try {
            Function<String, Object> r = (Function<String, Object>) early("room").get(null);
            if (r != null) all.addAll((List<String>) r.apply("log"));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError none) {
            // there is only this one
        }
        all.addAll(StartLog.take());
        return all;
    }

    private static Start left;
    /** With OpenGL: our context and the window it draws to. */
    private long context, contextOn;

    /** The first copy answers. */
    public static synchronized Object ask(String what) {
        if (what.equals("log")) return StartLog.take();
        Start s = what.equals("after") ? left : now;
        if (s == null) return what.equals("window") ? 0L : null;
        long context = 0, on = 0;
        boolean swap = false;
        if (s.context != 0) {   // OpenGL: the game has made its own context the current one meanwhile, and neither copy knows of the other's
            context = SDLVideo.SDL_GL_GetCurrentContext();
            on = SDLVideo.SDL_GL_GetCurrentWindow();
            swap = context != s.context;
            if (swap) SDLVideo.SDL_GL_MakeCurrent(s.contextOn, s.context);
        }
        try {
            switch (what) {
                case "window":
                    return s.window;
                case "awake":
                    s.followed = true;
                    return null;
                case "plan":
                    Plan p = s.plan;
                    return new Object[]{p.args, p.game, p.config, p.minecraft, p.antimatter, p.more, p.others, p.left, p.top, p.mods, p.note};
                case "backend":
                    return s.backend.getName();
                case "splash":
                    return s.title.splash;
                case "geometry":
                    s.known = true;
                    return s.numbers();
                case "tick":
                    return s.frame();
                case "paint":
                    if (!(s.backend instanceof VulkanBackend)) return false;   // OpenGL belongs to one thread
                    s.silent = s.followed;
                    try {
                        return s.frame();
                    } finally {
                        s.silent = false;
                    }
                case "leave":
                    now = null;
                    left = s;
                    StartLog.log("the first picture ends" + s.waited());
                    s.surface.close();   // only what has to go before the game can show pictures in this window: until its first one some systems show it black
                    s.typing(false);
                    return new Object[]{s.first, s.pressed, s.interval, s.menus == null ? null : s.menus.state(), s.width, s.height};
                case "after":
                    left = null;
                    if (s.menusMade != null) Menus.quiet();
                    if (s.pointing) SDLMouse.SDL_SetCursor(SDLMouse.SDL_GetDefaultCursor());
                    s.painter.close();
                    s.readers.shutdown();
                    s.files.close();
                    // The device stays open, unused, until the game ends: when it goes, NVIDIA's driver loses what the game's own needs to ask about the window, and crashes
                    return null;
                case "close":
                    fail(new IllegalStateException("the window is not needed any more"));
                    return null;
                case "aside":   // the loader has something to say in a window of its own, which is no fault of this one
                    fail(new IllegalStateException("the loader shows its own window"), false);
                    return null;
                default:
                    throw new IllegalArgumentException(what);
            }
        } catch (Throwable t) {
            if (what.equals("tick") || what.equals("paint")) {
                fail(t);
                return null;
            }
            StartLog.<RuntimeException>raise(t);
            return null;
        } finally {
            if (s.context != 0 && SDLVideo.SDL_GL_GetCurrentContext() == s.context) s.contextOn = SDLVideo.SDL_GL_GetCurrentWindow();
            if (swap) SDLVideo.SDL_GL_MakeCurrent(on, context);
        }
    }

    /** Set while another thread draws and the main one may use the window too: the mouse, the window's events and its size belong to that one then. */
    private boolean silent;

    /**
     * The game is about to work with the window system itself ({@link #awake}). Until then nothing but {@link #ask} touches it, one call at
     * a time, so that the thread that draws (Linux only) can listen to the mouse as well: the main one is busy for seconds with finding the
     * mods and with the game's blocks and items.
     */
    private boolean followed;
    /** The game's window object knows what the window is. Whatever is pressed from here on waits for the copy among the game's classes: full screen would change behind the object's back. */
    private boolean known;

    public static boolean on() {
        return now != null;
    }

    /** The line beside the logo that is already to be seen, once. */
    public static String splash() {
        Start s = now;
        if (s == null || s.splashUsed || s.title == null) return null;
        s.splashUsed = true;
        return s.title.splash;
    }

    static boolean taken() {
        Start s = now;
        return s != null && s.taken && s.surface != null;
    }

    /** The game did not take our window: it goes, and nothing of it stays behind. */
    static void drop() {
        Start s = now;
        if (s == null) return;
        if (s.room != null) {
            s.room.apply("close");
            now = null;
            s.free();
        } else fail(new IllegalStateException("the game has another window"));
    }

    /** Quit was pressed while the game loads. */
    static boolean leaving() {
        Start s = now;
        return s != null && s.fadeFrom == 0 && "menu.quit".equals(s.pressed);
    }

    /** The window goes. True: no other mods are there, so nobody has anything to finish. */
    static boolean away() {
        Start s = now;
        now = null;
        if (s == null) return false;
        StartLog.log("closed by the player");
        SDLVideo.SDL_HideWindow(s.window);
        s.memory.done(true);
        return !s.plan.others;
    }

    /** While the game loads its files: true when the frame was ours. */
    static boolean loading() {
        Start s = now;
        if (s == null || s.fadeFrom != 0) return false;
        s.hear();
        try {
            if (s.hand == 0) {
                s.hand = System.nanoTime();
                StartLog.log("the game runs, " + s.frames + " frames so far");
            }
            if (!s.frame()) {
                java.util.function.LongPredicate i = idle;
                if (i != null) i.test(s.next);
                else java.util.concurrent.locks.LockSupport.parkNanos(REST);
            }
            return true;
        } catch (Throwable t) {
            stop(t);
            return false;
        }
    }

    /** Mouse and keys while the game loads: it reads them, but has no screen to give them to. True: they were for us. */
    static boolean loadingButton(int button, boolean down, double x, double y) {
        Start s = now;
        if (s == null || s.fadeFrom != 0 || s.title == null) return false;
        s.button(button, down, x, y);
        return true;
    }

    static void loadingWheel(double lines) {
        Start s = now;
        if (s != null && s.fadeFrom == 0) s.wheel(lines);
    }

    static boolean loadingKey(int place, boolean down) {
        Start s = now;
        return s != null && s.fadeFrom == 0 && s.menus != null && s.menus.open() && (!down || s.key(place));
    }

    static boolean loadingText(String text) {
        Start s = now;
        return s != null && s.fadeFrom == 0 && s.text(text);
    }

    record Handed(String pressed, double x, double y, float spin, GpuSurface.Configuration config, StartMemory memory, Instant.NavHandOver menu) {
    }

    /** The game shows its own screen from now on; ours fades from it. */
    static Handed handOver() {
        Start s = now;
        if (s == null || s.fadeFrom != 0) return null;
        s.fadeFrom = System.nanoTime();
        s.typing(false);
        Instant.NavHandOver menu = s.menus == null ? null : s.menus.done();
        s.last = s.menus != null && s.menus.open();
        if (s.pointing) SDLMouse.SDL_SetCursor(SDLMouse.SDL_GetDefaultCursor());
        s.readers.shutdown();
        s.files.close();
        StartTitle.Spot p = s.pressed == null ? null : s.title.spot(s.pressed);
        StartLog.log("handed over after " + s.frames + " frames" + s.waited());
        return new Handed(p == null ? null : s.pressed, p == null ? 0 : p.x() + p.w() / 2.0, p == null ? 0 : p.y() + p.h() / 2.0, s.spin, s.config, s.memory, menu);
    }

    /** The last picture was a menu: it stays as it was while it fades. */
    private boolean last;

    /** Lays our last picture over the game's, a little less in every frame. spin: where the game's own panorama is. */
    static void fade(GpuTextureView game, float spin, int w, int h) {
        Start s = now;
        if (s == null || s.fadeFrom == 0) return;
        float t = (System.nanoTime() - s.fadeFrom) / 1e6f / FADE;
        try {
            if (t < 1 && w == s.width && h == s.height) {
                if (!s.last) {
                    s.mouse();
                    s.picture();
                    s.painter.draw(w, h, s.scale, -spin, s.quads);
                }
                s.painter.over(game, 1 - t);
                return;
            }
        } catch (Throwable x) {
            StartLog.log("fading stopped: " + x);
        }
        now = null;
        s.painter.close();
        StartLog.log("the early picture is gone");
    }

    // ---- when something goes wrong

    /** Readers, files and pictures nobody will take any more. */
    private void free() {
        readers.shutdownNow();
        files.close();
        if (painter == null) {
            if (made != null) made.whenComplete((v, e) -> {
                if (v != null) v.atlas.free();
            });
            if (walls != null) walls.whenComplete((v, e) -> {
                if (v != null) MemoryUtil.memFree(v);
            });
        }
    }

    /** Before the game has anything of ours: close everything, it starts as usual. */
    private static void fail(Throwable t) {
        fail(t, true);
    }

    /** counts: whether the next start goes without the early window because of this. */
    private static void fail(Throwable t, boolean counts) {
        Start s = now;
        now = null;
        if (s != null) s.free();
        StartLog.log("no early window: " + t);
        StringBuilder b = new StringBuilder();
        for (StackTraceElement e : t.getStackTrace()) if (b.length() < 1500) b.append("\n    ").append(e);
        StartLog.log("where:" + b + (t.getCause() == null ? "" : "\n  because of " + t.getCause()));
        if (s == null) return;
        s.memory.done(!counts);
        try {
            if (s.painter != null) s.painter.close();
            if (s.surface != null) s.surface.close();
            if (s.window != 0) SDLVideo.SDL_DestroyWindow(s.window);
            if (s.device != null) s.device.close();
            if (s.backend != null) s.backend.unloadLibrary();
        } catch (Throwable more) {
            StartLog.log("closing failed too: " + more);
        }
    }

    /** The game has the window already: it only loses our picture and shows its own loading screen. */
    private static void stop(Throwable t) {
        Start s = now;
        if (s != null && !s.taken) {
            fail(t);
            return;
        }
        now = null;
        StartLog.log("early picture stopped: " + t);
        if (s == null) return;
        s.free();
        try {
            if (s.surface != null && s.surface.isAcquired()) {   // a frame that broke in the middle: the game could never begin one of its own
                CommandEncoder e = s.device.createCommandEncoder();
                s.surface.blitFromTexture(e, s.painter.picture());
                e.submit();
                s.surface.present();
            }
        } catch (Throwable more) {
            StartLog.log("the last frame could not be finished: " + more);
        }
        try {
            if (s.painter != null) s.painter.close();
        } catch (Throwable more) {
            StartLog.log("closing failed too: " + more);
        }
        s.memory.done(false);
    }
}
