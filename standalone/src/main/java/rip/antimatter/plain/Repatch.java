package rip.antimatter.plain;

import rip.antimatter.core.*;

import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import java.util.*;

/**
 * The player switched something that needs other patches than the game jar holds. A second game jar for these settings is made once, next to
 * the installer's files, and this start continues with it. The jar the launcher knows stays as it is, so going back costs nothing.
 */
final class Repatch {
    private static final String ONCE = "antimatter.repatched";

    private Repatch() {
    }

    /** Whether the settings fit the patches in this game. */
    static boolean fits() throws IOException {
        InputStream in = Repatch.class.getResourceAsStream("/antimatter-baked.txt");
        if (in == null) return true;
        BufferedReader r = new BufferedReader(new InputStreamReader(in, "UTF-8"));
        try {
            return Config.patchKey().equals(r.readLine());
        } finally {
            r.close();
        }
    }

    /** Starts the fitting game, or returns false: then the game runs with the patches it has. */
    static boolean start(String[] args, String gameDir) {
        if (System.getProperty(ONCE) != null) return false;
        System.setProperty(ONCE, "true");
        try {
            Properties about = new Properties();
            InputStream in = Repatch.class.getResourceAsStream("/antimatter-install.properties");
            about.load(in);
            in.close();
            String version = about.getProperty("minecraft");
            Path me = Paths.get(Repatch.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            Path root = me.getParent().getParent();
            boolean instance = me.getParent().getFileName().toString().equals("libraries")
                    && Files.isRegularFile(root.resolve("patches/rip.antimatter.json"));
            Path home = instance ? root : root.getParent();
            Path work = home.resolve("antimatter").resolve(version), core = work.resolve("antimatter.jar"), folder = work.resolve("settings");
            Path vanilla = instance ? work.resolve("minecraft.jar") : home.resolve("versions").resolve(version).resolve(version + ".jar");
            if (!Files.isRegularFile(core) || !Files.isRegularFile(vanilla)) {
                Log.warn("These settings need new patches, but the installer's files are gone. Install Antimatter again to apply them.");
                return false;
            }
            Path game = folder.resolve(Integer.toHexString((Config.patchKey() + Files.size(me) + Files.getLastModifiedTime(me)).hashCode()) + ".jar");
            List<String> rest = new ArrayList<String>();
            for (String p : System.getProperty("java.class.path").split(java.util.regex.Pattern.quote(File.pathSeparator))) if (!p.isEmpty() && !Paths.get(p).toAbsolutePath().normalize().equals(me.toAbsolutePath().normalize())) rest.add(p);
            if (!Files.isRegularFile(game) && !make(game, core, vanilla, rest, gameDir)) return false;
            tidy(folder, game);
            URL[] path = new URL[rest.size() + 1];
            path[0] = game.toUri().toURL();
            for (int i = 0; i < rest.size(); i++) path[i + 1] = Paths.get(rest.get(i)).toUri().toURL();
            ClassLoader own = new URLClassLoader(path, ClassLoader.getSystemClassLoader().getParent());
            Thread.currentThread().setContextClassLoader(own);
            own.loadClass(PlainMain.class.getName()).getMethod("main", String[].class).invoke(null, (Object) args);
            return true;
        } catch (java.lang.reflect.InvocationTargetException game) {
            throw new RuntimeException(game.getCause());
        } catch (Exception e) {
            Log.warn("These settings could not be applied to the game: " + e);
            return false;
        }
    }

    private static boolean make(Path game, Path core, Path vanilla, List<String> libraries, String gameDir) throws Exception {
        long t = System.nanoTime();
        Files.createDirectories(game.getParent());
        // the class path as a jar that only names the others, as the installer does it
        StringBuilder urls = new StringBuilder(core.toUri().toASCIIString());
        Path shaders = core.resolveSibling("addons").resolve("antimatter_shaders.jar");
        boolean withShaders = Repatch.class.getResource("/antimatter-addons/antimatter_shaders.properties") != null;
        if (withShaders) {
            if (!Files.isRegularFile(shaders)) throw new IOException("Install Antimatter Shaders again to keep it when changing settings.");
            urls.append(' ').append(shaders.toUri().toASCIIString());
        }
        for (String l : libraries) urls.append(' ').append(Paths.get(l).toUri().toASCIIString());
        java.util.jar.Manifest m = new java.util.jar.Manifest();
        m.getMainAttributes().put(java.util.jar.Attributes.Name.MANIFEST_VERSION, "1.0");
        m.getMainAttributes().put(java.util.jar.Attributes.Name.CLASS_PATH, urls.toString());
        Path path = game.resolveSibling("patch.jar"), log = game.resolveSibling("patch.log");
        new java.util.jar.JarOutputStream(Files.newOutputStream(path), m).close();
        String java = Paths.get(System.getProperty("java.home"), "bin", File.separatorChar == '\\' ? "java.exe" : "java").toString();
        List<String> cmd = new ArrayList<String>(Arrays.asList(java, "-Dantimatter.patch=true", "-Dantimatter.gameDir=" + gameDir, "-Dantimatter.set=" + System.getProperty("antimatter.set", ""), "-cp", path.toString(), "rip.antimatter.install.Patcher", "--out", game.toString(), "--add", core.toString(), vanilla.toString()));
        if (withShaders) cmd.addAll(Arrays.asList("--add", shaders.toString()));
        int code = new ProcessBuilder(cmd).directory(game.getParent().toFile()).redirectErrorStream(true).redirectOutput(log.toFile()).start().waitFor();
        Log.info(code == 0 ? "New patches for these settings made in " + (System.nanoTime() - t) / 100000000 / 10.0 + " s" : "These settings could not be applied to the game, see " + log);
        return code == 0;
    }

    /** Keeps the two newest. */
    private static void tidy(Path folder, Path now) throws IOException {
        Files.setLastModifiedTime(now, FileTime.fromMillis(System.currentTimeMillis()));
        File[] all = folder.toFile().listFiles(new FilenameFilter() { @Override public boolean accept(File d, String n) { return n.endsWith(".jar") && !n.equals("patch.jar"); } });
        if (all == null) return;
        Arrays.sort(all, new Comparator<File>() { @Override public int compare(File a, File b) { return Long.compare(b.lastModified(), a.lastModified()); } });
        for (int i = 2; i < all.length; i++) {
            if (all[i].toPath().equals(now)) continue;
            // Windows may still have a previous version open in another client.
            try { Files.deleteIfExists(all[i].toPath()); }
            catch (IOException busy) { /* Try again at the next launch. */ }
        }
    }
}
