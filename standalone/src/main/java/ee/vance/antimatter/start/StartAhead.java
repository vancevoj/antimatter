package ee.vance.antimatter.start;

import org.lwjgl.Version;
import org.lwjgl.system.Configuration;
import org.lwjgl.system.Platform;
import org.lwjgl.system.SharedLibrary;
import org.lwjgl.system.linux.DynamicLinkLoader;
import org.lwjgl.vulkan.VK;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/** What the game does before its window, on other cores while the window is already there. */
public final class StartAhead {
    private StartAhead() {
    }

    private static Path part() {
        return Path.of(Version.getVersion().replace(' ', '-'), Platform.getArchitecture().name().toLowerCase(Locale.ROOT));
    }

    /** Where the libraries go, as the game sets it. Before anything loads one, and once. */
    public static synchronized void place() {
        String to = Configuration.SHARED_LIBRARY_EXTRACT_PATH.get();
        if (to != null && !Path.of(to).endsWith(part())) Configuration.SHARED_LIBRARY_EXTRACT_PATH.set(Path.of(to).resolve(part()).toString());
    }

    /**
     * What decides which patches the game needs: the settings file, the switches given to Java and the game jar itself. The same as at
     * the last start, which needed no other jar: this one needs none either, and the window need not wait for the settings.
     */
    public static String fingerprint(Path config, Path jar) {
        java.util.zip.CRC32 c = new java.util.zip.CRC32();
        try {
            c.update(java.nio.file.Files.readAllBytes(config.resolve("antimatter.properties")));
            c.update((java.nio.file.Files.size(jar) + " " + java.nio.file.Files.getLastModifiedTime(jar).toMillis()).getBytes());
        } catch (java.io.IOException | RuntimeException none) {
            return null;
        }
        for (String k : new java.util.TreeSet<>(System.getProperties().stringPropertyNames())) if (k.startsWith("antimatter.")) c.update((k + "=" + System.getProperty(k)).getBytes());
        c.update(String.valueOf(System.getenv("ANTIMATTER_SAFE")).getBytes());
        return Long.toHexString(c.getValue());
    }

    /** Whether the early window is wanted and the game jar as it is fits these settings: the last start said so, or there are none yet. */
    public static boolean known(Path config, String fingerprint) {
        if (!java.nio.file.Files.exists(config.resolve("antimatter.properties"))) return ee.vance.antimatter.early.Instant.DEFAULT_ON && System.getProperty("antimatter.set") == null && !Boolean.getBoolean("antimatter.safe") && System.getenv("ANTIMATTER_SAFE") == null;
        return fingerprint != null && fingerprint.equals(new StartMemory(config).get("settings"));
    }

    /** The early window is switched off: when it comes back it starts without a memory of failures. */
    public static void forget(Path config) {
        StartMemory.forget(config);
    }

    /** At the end of the game: the next start knows the settings as they are now, or finds out what they need. */
    public static void note(Path config, String fingerprint) {
        StartMemory m = new StartMemory(config);
        if (java.util.Objects.equals(m.get("settings"), fingerprint)) return;
        m.set("settings", fingerprint == null ? "" : fingerprint);
        m.save();
    }

    /** What several threads need at once is made ready on one, before the first of them starts: two threads that wait for each other's class would never end. */
    static void core() {
        org.lwjgl.system.Library.initialize();
        for (String c : new String[]{"org.lwjgl.system.MemoryUtil", "org.lwjgl.system.MemoryStack", "org.lwjgl.system.APIUtil", "org.lwjgl.system.JNI", "org.lwjgl.system.Checks", "org.lwjgl.system.Callback", "org.lwjgl.system.ThreadLocalUtil", "org.lwjgl.PointerBuffer", "org.lwjgl.BufferUtils"}) ready(c);
        try (java.io.InputStream in = StartAhead.class.getResourceAsStream("/antimatter-start/first.txt")) {
            if (in != null) for (String c : new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).split("\n")) if (!c.isBlank()) ready(c.trim());
        } catch (java.io.IOException e) {
            StartLog.log("first.txt: " + e);
        }
        if (!known()) ready("org.lwjgl.opengl.GL");
        vulkan();
        StartLog.log("shared classes ready");
    }

    /**
     * Linux: Vulkan's and OpenGL's libraries come from the system, and LWJGL asks where such a file lies. The C library answers that under a
     * lock, and LWJGL opens the file once more meanwhile, which needs a second lock. Another thread that opens or closes any library at that
     * moment (a graphics driver, the game's own libraries, Java) holds the second and waits for the first: both wait forever. The game loads
     * everything on one thread and never meets this. Here the place is read from the list of what is mapped, without a lock, and LWJGL is told.
     */
    private static boolean known() {
        if (told || Platform.get() != Platform.LINUX) return true;
        told = true;
        try {
            if (Configuration.VULKAN_LIBRARY_NAME.get() == null) {
                String file = file("vkGetInstanceProcAddr", "libvulkan.so.1");
                if (file != null) {
                    Configuration.VULKAN_EXPLICIT_INIT.set(true);
                    VK.create(new Known(org.lwjgl.system.Library.loadNative(VK.class, "org.lwjgl.vulkan", file), file));
                }
            }
            if ("wayland".equals(System.getenv("XDG_SESSION_TYPE")) && Configuration.EGL_LIBRARY_NAME.get() == null) {
                String file = file("eglGetProcAddress", Configuration.EGL_LIBRARY_NAME_DEFAULTS());
                if (file == null) return false;
                Configuration.EGL_LIBRARY_NAME.set(file);
            }
            if (Configuration.OPENGL_LIBRARY_NAME.get() == null) {
                String file = file("glXGetProcAddress", Configuration.OPENGL_LIBRARY_NAME_DEFAULTS());
                if (file == null) return false;
                Configuration.OPENGL_LIBRARY_NAME.set(file);
            }
            return true;
        } catch (Throwable t) {
            StartLog.log("the system's libraries are loaded LWJGL's way: " + t);
            return false;
        }
    }

    private static boolean told;

    /** The file of the first of these libraries that is there, by the address of something in it. */
    private static String file(String symbol, String... names) throws java.io.IOException {
        for (String name : names) {
            long library = DynamicLinkLoader.dlopen(name, DynamicLinkLoader.RTLD_LAZY | DynamicLinkLoader.RTLD_LOCAL);
            if (library == 0) continue;
            long at = DynamicLinkLoader.dlsym(library, symbol);
            if (at == 0) return null;
            for (String line : java.nio.file.Files.readAllLines(Path.of("/proc/self/maps"))) {
                int slash = line.indexOf('/'), dash = line.indexOf('-'), space = line.indexOf(' ');
                if (slash < 0 || Long.compareUnsigned(at, Long.parseUnsignedLong(line, 0, dash, 16)) < 0 || Long.compareUnsigned(at, Long.parseUnsignedLong(line, dash + 1, space, 16)) >= 0) continue;
                String file = line.substring(slash);
                return java.nio.file.Files.exists(Path.of(file)) ? file : null;
            }
            return null;
        }
        return null;
    }

    /** A library that knows where it lies. */
    private static final class Known extends SharedLibrary.Delegate {
        private final String file;

        Known(SharedLibrary of, String file) {
            super(of);
            this.file = file;
        }

        @Override
        public String getPath() {
            return file;
        }

        @Override
        public long getFunctionAddress(java.nio.ByteBuffer name) {
            return library.getFunctionAddress(name);
        }
    }

    private static void ready(String c) {
        try {
            Class.forName(c, true, StartAhead.class.getClassLoader());
        } catch (ClassNotFoundException | LinkageError e) {
            StartLog.log("not there: " + c);
        }
    }

    /** Whether the Vulkan loader is there; loads it when nobody has. */
    public static synchronized boolean vulkan() {
        try {
            return VK.getFunctionProvider() != null;
        } catch (Throwable t) {
            StartLog.log("no Vulkan loader: " + t);
            return false;
        }
    }

    /** Minecraft's own steps, in groups that do not need each other's classes (checked with the JVM's list of initialized classes: only those in first.txt are in both). */
    public static List<Start.Work> game() {
        return game(() -> {
        });
    }

    private static java.util.concurrent.CountDownLatch settings;

    /** Antimatter's own settings, when they are read beside the window: the graphics device is made after them. */
    static void settled() throws InterruptedException {
        if (settings != null) settings.await();
    }

    /** first: read Antimatter's settings, before anything of the game runs. */
    public static List<Start.Work> game(Start.Work first) {
        java.util.concurrent.CountDownLatch read = settings = new java.util.concurrent.CountDownLatch(1);
        return List.of(() -> {   // in this order, as in the game: the registries read some of the data fixers
            try {
                first.run();
            } finally {
                read.countDown();
            }
            StartLog.log("settings ready");
            net.minecraft.SharedConstants.tryDetectVersion();
            net.minecraft.util.datafix.DataFixers.optimize(net.minecraft.util.datafix.DataFixTypes.TYPES_FOR_LEVEL_LIST);
            StartLog.log("data fixers ready");
            net.minecraft.server.Bootstrap.bootStrap();
            StartLog.log("registries ready");
            net.minecraft.client.ClientBootstrap.bootstrap();
        }, () -> {
            com.mojang.blaze3d.platform.NativeLibrariesBootstrap.loadLibraries();
            StartLog.log("libraries loaded");
            read.await();
            net.minecraft.SharedConstants.tryDetectVersion();
            net.minecraft.CrashReport.preload();
            StartLog.log("crash report ready");
        });
    }
}
