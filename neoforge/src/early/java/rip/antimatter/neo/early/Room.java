package rip.antimatter.neo.early;

import java.io.IOException;
import java.io.InputStream;
import java.net.JarURLConnection;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Load the window and graphics in their own class loader until NeoForge takes over. On 26.3 the installer
 * normally puts the patched client in the libraries directory, outside the launcher's class path.
 */
final class Room extends URLClassLoader {
    static {
        registerAsParallelCapable();
    }

    private static final String[] INSIDE = {"com.mojang.renderpearl.", "com.mojang.blaze3d.", "net.minecraft.", "rip.antimatter.start.", "rip.antimatter.early."};
    private final Path game, own;

    private Room(Path game, Path own, Path loader, ClassLoader above) throws IOException {
        super("Antimatter start", new URL[]{own.toUri().toURL(), game.toUri().toURL()}, above);
        if (Files.isRegularFile(loader)) addURL(loader.toUri().toURL());
        this.game = game;
        this.own = own;
    }

    static Room open(String version) throws IOException {
        URL u = ClassLoader.getSystemClassLoader().getResource("net/minecraft/client/main/Main.class");
        try {
            Path loader = Path.of(System.getProperty("libraryDirectory", "libraries"), "net", "neoforged",
                    "neoforge", version, "neoforge-" + version + "-universal.jar");
            Path client = Path.of(System.getProperty("libraryDirectory", "libraries"), "net", "neoforged",
                    "minecraft-client-patched", version, "minecraft-client-patched-" + version + ".jar");
            if (u != null && u.openConnection() instanceof JarURLConnection c) client = Path.of(c.getJarFileURL().toURI());
            if (!Files.isRegularFile(client)) throw new IOException("Missing Minecraft client for NeoForge " + version);
            return new Room(client, Path.of(Room.class.getProtectionDomain().getCodeSource().getLocation().toURI()), loader, Room.class.getClassLoader());
        } catch (java.net.URISyntaxException e) {
            throw new IOException(e);
        }
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        for (String s : INSIDE) if (name.startsWith(s)) synchronized (getClassLoadingLock(name)) {
            Class<?> c = findLoadedClass(name);
            return c != null ? c : findClass(name);
        }
        return super.loadClass(name, resolve);
    }

    /**
     * Loads (without running anything) all that the window can ever need. NeoForge guards the game's packages as soon as it knows
     * them, from then on nobody but the game may load from them.
     */
    void fill() throws IOException {
        int n = 0;
        boolean windows = System.getProperty("os.name").toLowerCase(java.util.Locale.ROOT).contains("win");
        try (JarFile j = new JarFile(game.toFile(), false)) {
            for (Enumeration<JarEntry> e = j.entries(); e.hasMoreElements(); ) {
                String f = e.nextElement().getName();
                if (f.startsWith("com/mojang/renderpearl/") && f.endsWith(".class") && !f.endsWith("-info.class") && (windows || !f.contains("/dx/") && !f.contains("D3D12"))) n += load(f);
            }
        }
        try (JarFile j = new JarFile(own.toFile(), false)) {
            for (Enumeration<JarEntry> e = j.entries(); e.hasMoreElements(); ) {
                String f = e.nextElement().getName();
                if ((f.startsWith("rip/antimatter/start/") || f.startsWith("rip/antimatter/early/")) && f.endsWith(".class")) n += load(f);
            }
        }
        try (InputStream in = Room.class.getResourceAsStream("/antimatter-start/classes.txt")) {
            if (in != null) for (String l : new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).split("\n")) if (!l.isBlank()) n += load(l.trim());
        }
        full = true;
    }

    private int load(String file) {
        try {
            loadClass(file.replace(".class", "").replace('/', '.'), false);
            return 1;
        } catch (ClassNotFoundException | LinkageError e) {
            return 0;
        }
    }

    /** Debug: names every class the filling missed, to add to classes.txt. */
    private volatile boolean full;

    @Override
    protected Class<?> findClass(String name) throws ClassNotFoundException {
        return super.findClass(name);
    }
}
