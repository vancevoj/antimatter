package rip.antimatter.neo.early;

import net.neoforged.fml.ModLoadingIssue;
import net.neoforged.fml.earlydisplay.DisplayWindow;
import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.fml.loading.ProgramArgs;
import net.neoforged.neoforgespi.earlywindow.ImmediateWindowProvider;
import org.jspecify.annotations.Nullable;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The early window NeoForge shows: Minecraft's own, with its title screen (see the start package). The game takes the same
 * window over. When it cannot be opened NeoForge goes on without an early window, as with the setting off.
 */
public final class EarlyWindow implements ImmediateWindowProvider {
    /** The start package's first copy, for the one among the game's classes, which sets the other two when it has the window. */
    public static Function<String, Object> room;
    public static Runnable tick;
    public static long window;

    private static Thread owner;
    private static long heard;
    private static boolean hearing;

    /**
     * Another moment for the window, asked for whenever a class of the game is prepared: NeoForge itself looks in on it only now
     * and then, and a click would wait seconds. Only on the thread the window belongs to, and only as long as the picture is drawn by
     * the first copy, whose classes nobody changes: the copy among the game's would load classes in the middle of the preparation of another.
     */
    public static void breathe() {
        if (hearing || tick != null || room == null || Thread.currentThread() != owner) return;
        long now = System.nanoTime();
        if (now - heard < 8_000_000L) return;
        hearing = true;
        try {
            room.apply("tick");
        } catch (RuntimeException | LinkageError none) {
            room = null;
        } finally {
            hearing = false;
            heard = System.nanoTime();
        }
    }

    private boolean chosen;
    private ProgramArgs arguments;
    private Method ask;

    @Override
    public String name() {
        return chosen ? EarlyChoice.OWN : EarlyChoice.OURS;   // the name NeoForge writes into its settings stays its own
    }

    @Override
    public void initialize(ProgramArgs arguments) {
        chosen = true;
        this.arguments = arguments;
        EarlyChoice.restore();
        try {
            String neo = FMLLoader.getCurrent().getVersionInfo().neoForgeVersion();
            Room room = Room.open(neo);
            Thread fill = Thread.ofPlatform().daemon().name("Antimatter start classes").start(() -> {
                try {
                    room.fill();
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
            Class<?> start = Class.forName("rip.antimatter.start.Start", true, room), plan = Class.forName("rip.antimatter.start.Start$Plan", true, room);
            ask = start.getMethod("ask", String.class);
            String minecraft = FMLLoader.getCurrent().getVersionInfo().mcVersion();
            Path own = Path.of(System.getProperty("libraryDirectory", "libraries")).resolve(Path.of("net", "neoforged", "neoforge", String.valueOf(neo), "neoforge-" + neo + "-universal.jar"));
            Object p = plan.getConstructors()[0].newInstance(arguments.getArguments(), FMLPaths.GAMEDIR.get(), FMLPaths.CONFIGDIR.get(), minecraft, version(), Files.isRegularFile(own) ? own : null, EarlyChoice.others,
                    lines(neo, minecraft), top(neo), "neoforge/textures/gui/sprites/icon/neo_logo.png", EarlyChoice.others ? "Loading mods" : null, null);
            boolean open = (Boolean) start.getMethod("open", plan).invoke(null, p);
            fill.join();
            owner = Thread.currentThread();
            EarlyWindow.room = this::ask;   // without a window too: it says why in the game's log
            if (!open) return;
            // NeoForge looks in on the window only now and then: the picture moves on by itself in between. Only on Linux: on Windows
            // showing a picture can wait for the thread that made the window, which may be waiting for this one
            if (System.getProperty("os.name").toLowerCase(java.util.Locale.ROOT).contains("linux")) Thread.ofPlatform().daemon().name("Antimatter start picture").start(() -> {
                while (tick == null && ask("window") instanceof Long w && w != 0) if (ask("paint") != Boolean.TRUE) java.util.concurrent.locks.LockSupport.parkNanos(2_000_000);
            });
        } catch (Throwable t) {
            System.out.println("[Antimatter] no early window: " + (t instanceof InvocationTargetException i ? i.getCause() : t));
        }
    }

    private static String version() {
        String v = EarlyWindow.class.getPackage().getImplementationVersion();
        return v == null ? "dev" : v;
    }

    /** What NeoForge's title says at the lower left, from the bottom up, when nothing is noted from the last start: the game, NeoForge and Antimatter are three mods to it. */
    private static List<String> lines(String neo, String minecraft) {
        return List.of("NeoForge " + neo + " (3 mods)", "Minecraft " + minecraft);
    }

    private static List<String> top(String neo) {
        return neo != null && neo.contains("-beta") ? List.of("ffff5555 WARNING: NeoForge Beta", "ffffffff Major issues may arise, verify before reporting.") : List.of();
    }

    private Object ask(String what) {
        try {
            return ask.invoke(null, what);
        } catch (InvocationTargetException e) {
            throw new RuntimeException(e.getCause());
        } catch (IllegalAccessException e) {
            throw new RuntimeException(e);
        }
    }

    @Override
    public void periodicTick() {
        if (tick != null) tick.run();
        else if (ask != null) ask("tick");
    }

    @Override
    public void stopEventPolling() {
    }

    /**
     * The window the game made is this one: it stays where it is and as large as it is. When the game made another one after all
     * (a mod changes that part of it), ours goes and the new one comes up in its place.
     */
    @Override
    public WindowState handOverToMinecraft(Supplier<Object> backend) {
        long w = window;
        if (tick == null && ask != null && ask("window") instanceof Long own) w = own;
        int[] at = {0, 0, 854, 480};
        long flags = 0;
        boolean known = false;
        if (w != 0) try (var st = org.lwjgl.system.MemoryStack.stackPush()) {
            var a = st.mallocInt(1);
            var b = st.mallocInt(1);
            if (org.lwjgl.sdl.SDLVideo.SDL_GetWindowSize(w, a, b)) {
                at[2] = a.get(0);
                at[3] = b.get(0);
            }
            if (tick == null && org.lwjgl.sdl.SDLVideo.SDL_GetWindowPosition(w, a, b)) {
                known = true;
                at[0] = a.get(0);
                at[1] = b.get(0);
            }
            if (tick == null) flags = org.lwjgl.sdl.SDLVideo.SDL_GetWindowFlags(w);
        }
        if (tick == null && w != 0) ask("close");
        return new WindowState(at[0], at[1], at[2], at[3], known, (flags & org.lwjgl.sdl.SDLVideo.SDL_WINDOW_MINIMIZED) != 0, (flags & org.lwjgl.sdl.SDLVideo.SDL_WINDOW_MAXIMIZED) != 0, (flags & org.lwjgl.sdl.SDLVideo.SDL_WINDOW_FULLSCREEN) != 0);
    }

    @Override
    public void updateProgress(String message) {
    }

    @Override
    public void completeProgress() {
    }

    @Override
    public void setMinecraftVersion(String version) {
    }

    @Override
    public void setNeoForgeVersion(String version) {
    }

    @Override
    public void close() {
    }

    @Override
    public void crash(String message) {
        gone();
        new DisplayWindow().crash(message);
    }

    /** Something the player has to know (a mod is missing, two do not fit): NeoForge's own window says it. */
    @Override
    public void displayFatalErrorAndExit(List<ModLoadingIssue> issues, @Nullable Path mods, @Nullable Path log, @Nullable Path report) {
        gone();
        DisplayWindow own = new DisplayWindow();
        own.initialize(arguments);
        own.displayFatalErrorAndExit(issues, mods, log, report);
    }

    private void gone() {
        try {
            if (tick == null) {
                if (ask != null) ask("aside");
            } else org.lwjgl.sdl.SDLVideo.SDL_HideWindow(window);
        } catch (Throwable ignored) {
            // the message matters more
        }
    }
}
