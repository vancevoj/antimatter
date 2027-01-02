package rip.antimatter.fabric;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Function;

/**
 * The window before other mods have added their patches, as Essential does it in Fabric's first step: whatever class of the game is there by then is
 * lost to them. So the window gets the game's window and graphics classes for itself, read from Minecraft's own jar by a loader of their own, and the
 * real game later loads its classes as if nobody had touched them. The start package among the game's classes follows with the game's main method.
 */
public final class EarlyRoom extends URLClassLoader {
    static {
        registerAsParallelCapable();
    }

    /** The start package's first copy, for the one among the game's classes, which sets the other two when it has the window. Found by name (Start.early). */
    public static Function<String, Object> room;
    public static Runnable tick;
    public static long window;

    private static final String[] INSIDE = {"com.mojang.renderpearl.", "com.mojang.blaze3d.", "net.minecraft.", "rip.antimatter.start.", "rip.antimatter.early."};

    private EarlyRoom(Path own, Path game) throws IOException {
        super("Antimatter start", new URL[]{own.toUri().toURL(), game.toUri().toURL()}, EarlyRoom.class.getClassLoader());
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        for (String s : INSIDE) if (name.startsWith(s)) synchronized (getClassLoadingLock(name)) {
            Class<?> c = findLoadedClass(name);
            return c != null ? c : findClass(name);
        }
        return super.loadClass(name, resolve);
    }

    private static Path jar(String mod, String with) throws IOException {
        ModContainer m = FabricLoader.getInstance().getModContainer(mod).orElseThrow();
        for (Path p : m.getOrigin().getPaths()) if (Files.isRegularFile(p)) try (var z = new java.util.zip.ZipFile(p.toFile())) {
            if (z.getEntry(with) != null) return p;
        }
        throw new IOException("the jar of " + mod + " is not known");
    }

    /** False: there is no window from here, it has to wait for the game's main method. plan: what Start.Plan takes, in its order. */
    static boolean open(Object... plan) {
        try {
            EarlyRoom loader = new EarlyRoom(jar("antimatter", "rip/antimatter/start/Start.class"), jar("minecraft", "net/minecraft/client/main/Main.class"));
            Class<?> start = Class.forName("rip.antimatter.start.Start", true, loader), p = Class.forName("rip.antimatter.start.Start$Plan", true, loader);
            Method ask = start.getMethod("ask", String.class);
            Function<String, Object> r = what -> {
                try {
                    return ask.invoke(null, what);
                } catch (InvocationTargetException e) {
                    throw new RuntimeException(e.getCause());
                } catch (IllegalAccessException e) {
                    throw new RuntimeException(e);
                }
            };
            boolean open = (Boolean) start.getMethod("open", p).invoke(null, p.getConstructors()[0].newInstance(plan));
            room = r;   // without a window too: it says why in the game's log
            // The game's thread is busy with the mods now: the picture moves on by itself. Only on Linux: on Windows showing a picture can wait for the thread that made the window
            if (open && System.getProperty("os.name").toLowerCase(java.util.Locale.ROOT).contains("linux")) Thread.ofPlatform().daemon().name("Antimatter start picture").start(() -> {
                while (tick == null && r.apply("window") instanceof Long w && w != 0) if (r.apply("paint") != Boolean.TRUE) LockSupport.parkNanos(2_000_000);
            });
            return true;
        } catch (Throwable t) {
            System.out.println("[Antimatter] no window before the other mods: " + (t instanceof InvocationTargetException i ? i.getCause() : t));
            room = null;
            return false;
        }
    }
}
