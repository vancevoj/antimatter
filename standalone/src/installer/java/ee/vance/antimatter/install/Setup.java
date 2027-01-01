package ee.vance.antimatter.install;

import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.Charset;
import java.nio.file.*;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.jar.*;
import java.util.regex.Pattern;

/**
 * Adds Antimatter to the Minecraft Launcher as its own version. Everything of Minecraft comes from the player's own
 * folder or, when missing, straight from Mojang; the patched game is made here, on this computer.
 */
final class Setup {
    interface Progress { void step(String text, int percent); }

    static final Charset UTF8 = Charset.forName("UTF-8");
    private static final String MANIFEST = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";

    /** A problem the player can do something about: the text is shown as it is. */
    static final class Problem extends Exception {
        Problem(String text) { super(text); }
    }

    final Place place;
    final Path mc;
    final String minecraft, version, id;
    private final Path self;
    private final Progress progress;

    /** An add-on (Antimatter Shaders) to install as well, or null. */
    Path addOn;

    Setup(Place place, Path self, Properties about, Progress progress) {
        this.place = place;
        this.mc = place.folder;
        this.self = self;
        this.minecraft = about.getProperty("minecraft");
        this.version = about.getProperty("version");
        this.id = "Antimatter " + minecraft;
        this.progress = progress;
    }

    void run() throws Exception {
        if (place.kind == Place.Kind.NO_WAY) throw new Problem(place.advice(minecraft));
        if (!Files.isDirectory(mc)) throw new Problem("This folder does not exist. Start the launcher once, then try again.");
        progress.step("Checking Minecraft " + minecraft, 2);
        Instances instance = place.kind == Place.Kind.INSTANCES ? new Instances(place, minecraft, version) : null;
        Path home = instance == null ? mc : instance.root;
        Path gameDir = instance == null ? mc : instance.gameDir;
        Path work = home.resolve("antimatter").resolve(minecraft);
        Path target = mc.resolve("versions").resolve(id);
        if (instance == null) checkTarget(target);
        List<Profile> profiles = instance == null ? profiles() : Collections.<Profile>emptyList();
        Path dir = mc.resolve("versions").resolve(minecraft);
        Path jsonFile = instance == null ? dir.resolve(minecraft + ".json") : work.resolve("minecraft.json");
        Path jar = instance == null ? dir.resolve(minecraft + ".jar") : work.resolve("minecraft.jar");
        Map<String, Object> json = null;
        if (Files.isRegularFile(jsonFile)) {
            try {
                json = Json.object(Json.read(text(jsonFile)));
                Json.object(Json.object(json.get("downloads")).get("client")).get("sha1");
            } catch (RuntimeException damaged) {
                json = null;
            }
        }
        if (json == null) {
            for (Object v : Json.list(Json.object(Json.read(new String(fetch(MANIFEST), UTF8))).get("versions"))) {
                Map<String, Object> e = Json.object(v);
                if (minecraft.equals(e.get("id"))) {
                    download((String) e.get("url"), jsonFile, (String) e.get("sha1"));
                    json = Json.object(Json.read(text(jsonFile)));
                }
            }
            if (json == null) throw new Problem("Mojang does not list Minecraft " + minecraft + ".");
        }
        Path java = java(Integer.parseInt(String.valueOf(Json.object(json.get("javaVersion")).get("majorVersion"))));
        Map<String, Object> downloads = Json.object(json.get("downloads"));
        progress.step("Getting Minecraft " + minecraft, 6);
        get(downloads.get("client"), jar);
        Files.createDirectories(work);
        progress.step("Getting its libraries", 15);
        List<Path> libs = new ArrayList<Path>();
        List<Object> all = Json.list(json.get("libraries"));
        for (int i = 0; i < all.size(); i++) {
            Map<String, Object> l = Json.object(all.get(i));
            if (!allowed(l.get("rules"))) continue;
            Object d = l.get("downloads") == null ? null : Json.object(l.get("downloads")).get("artifact");
            if (d == null) continue;
            Path libraries = mc.resolve("libraries");
            Path p = libraries.resolve((String) Json.object(d).get("path")).normalize();
            if (!p.startsWith(libraries)) throw new Problem("Unexpected library path.");
            get(d, p);
            libs.add(p);
            progress.step("Getting its libraries", 15 + 45 * (i + 1) / all.size());
        }

        progress.step("Adding Antimatter", 62);
        if (instance == null) Files.createDirectories(target);
        Path made = work.resolve("game.jar");
        // Both stay in the game folder: an add-on can come later, and a new version finds the add-ons again.
        Path core = work.resolve("antimatter.jar"), folder = work.resolve("addons");
        if (!same(self, core)) Files.copy(self, core, StandardCopyOption.REPLACE_EXISTING);
        Files.createDirectories(folder);
        if (addOn != null && !same(addOn, folder.resolve(addOnName(addOn)))) Files.copy(addOn, folder.resolve(addOnName(addOn)), StandardCopyOption.REPLACE_EXISTING);
        List<Path> addOns = new ArrayList<Path>();
        DirectoryStream<Path> found = Files.newDirectoryStream(folder, "*.jar");
        try {
            for (Path p : found) if (addOnName(p) != null) addOns.add(p);
        } finally {
            found.close();
        }
        StringBuilder cp = new StringBuilder(core.toString());
        for (Path p : addOns) cp.append(File.pathSeparator).append(p);
        for (Path p : libs) cp.append(File.pathSeparator).append(p);
        // The class path goes through an empty jar that names the others: it is longer than Windows allows on a command line, and Java 8 reads no argument files.
        Path path = work.resolve("patch.jar");
        StringBuilder urls = new StringBuilder();
        for (String p : cp.toString().split(Pattern.quote(File.pathSeparator))) urls.append(urls.length() == 0 ? "" : " ").append(Paths.get(p).toUri().toASCIIString());
        Manifest m = new Manifest();
        m.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        m.getMainAttributes().put(Attributes.Name.CLASS_PATH, urls.toString());
        new JarOutputStream(Files.newOutputStream(path), m).close();
        List<String> cmd = new ArrayList<String>(Arrays.asList(java.toString(), "-Dantimatter.patch=true", "-Dantimatter.gameDir=" + gameDir, "-cp", path.toString(), "ee.vance.antimatter.install.Patcher",
                "--out", made.toString(), "--add", core.toString()));
        for (Path p : addOns) cmd.addAll(Arrays.asList("--add", p.toString()));
        cmd.add(jar.toString());
        Process p = new ProcessBuilder(cmd).directory(work.toFile()).redirectErrorStream(true).redirectOutput(work.resolve("install.log").toFile()).start();
        p.getOutputStream().close();
        for (int k = 62; ; k = Math.min(94, k + 1)) {
            try {
                if (p.exitValue() != 0) throw new Problem("Adding Antimatter failed. Please send this file:\n" + work.resolve("install.log"));
                break;
            } catch (IllegalThreadStateException running) {
                progress.step("Adding Antimatter", k);
                Thread.sleep(150);
            }
        }

        progress.step("Adding it to the launcher", 96);
        if (instance != null) {
            instance.install(made);
            progress.step("Done", 100);
            return;
        }
        for (Profile profile : profiles) profile.check();
        for (Profile profile : profiles) profile.backup();
        move(made, target.resolve(id + ".jar"));
        Map<String, Object> mine = new LinkedHashMap<String, Object>(json);
        mine.put("id", id);
        mine.put("mainClass", "ee.vance.antimatter.plain.PlainMain");
        mine.put("type", "release");
        // Without these the launcher would put Mojang's jar back in place of the patched one.
        mine.remove("downloads");
        write(target.resolve(id + ".json"), Json.write(mine));
        for (Profile profile : profiles) write(profile.file, profile.after);
        progress.step("Done", 100);
    }

    private static boolean same(Path a, Path b) throws IOException { return Files.exists(b) && Files.isSameFile(a, b); }

    /** The file name an add-on for this Minecraft version is kept under, or null when the file is something else. */
    private String addOnName(Path jar) throws IOException {
        java.util.zip.ZipFile z = new java.util.zip.ZipFile(jar.toFile());
        try {
            for (Enumeration<? extends java.util.zip.ZipEntry> e = z.entries(); e.hasMoreElements(); ) {
                java.util.zip.ZipEntry x = e.nextElement();
                if (!x.getName().startsWith("antimatter-addons/") || !x.getName().endsWith(".properties")) continue;
                Properties p = new Properties();
                InputStream in = z.getInputStream(x);
                p.load(in);
                in.close();
                return minecraft.equals(p.getProperty("minecraft")) ? p.getProperty("id") + ".jar" : null;
            }
        } finally {
            z.close();
        }
        return null;
    }

    private void checkTarget(Path folder) throws Problem, IOException {
        Path info = folder.resolve(id + ".json");
        if (!Files.exists(info) && !Files.exists(folder.resolve(id + ".jar"))) return;
        if (Files.isRegularFile(info)) {
            try {
                Map<String, Object> old = Json.object(Json.read(text(info)));
                if (id.equals(old.get("id")) && "ee.vance.antimatter.plain.PlainMain".equals(old.get("mainClass"))) return;
            } catch (RuntimeException damaged) {
                // Leave an unknown installation alone.
            }
        }
        throw new Problem("Another version already uses this folder. Move it before installing.\n" + folder);
    }

    /** Prepare both files before changing either. A launcher opened during installation may write its own changes. */
    private List<Profile> profiles() throws IOException, Problem {
        List<Profile> found = new ArrayList<Profile>();
        for (String name : new String[]{"launcher_profiles.json", "launcher_profiles_microsoft_store.json"}) {
            Path file = mc.resolve(name);
            if (Files.exists(file)) found.add(new Profile(file, text(file)));
        }
        if (found.isEmpty()) found.add(new Profile(mc.resolve("launcher_profiles.json"), null));
        return found;
    }

    private final class Profile {
        final Path file;
        final String before, after;

        Profile(Path file, String before) throws IOException, Problem {
            this.file = file;
            this.before = before;
            try {
                after = Json.write(withProfile(before == null ? new LinkedHashMap<String, Object>() : Json.object(Json.read(before))));
            } catch (RuntimeException damaged) {
                throw new Problem("The launcher file could not be read. It was left unchanged.\n" + file);
            }
        }

        void check() throws IOException, Problem {
            if (before == null ? Files.exists(file) : !Files.isRegularFile(file) || !before.equals(text(file)))
                throw new Problem("The launcher file changed. Close the launcher and try again.");
        }

        void backup() throws IOException {
            if (before != null) Files.copy(file, file.resolveSibling(file.getFileName() + ".before-antimatter"), StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private Map<String, Object> withProfile(Map<String, Object> all) throws IOException {
        Map<String, Object> profiles = all.get("profiles") == null ? new LinkedHashMap<String, Object>() : Json.object(all.get("profiles"));
        String base = "antimatter-" + minecraft, key = base;
        for (int i = 2; profiles.containsKey(key); i++) {
            Object existing = profiles.get(key);
            if (existing instanceof Map && id.equals(Json.object(existing).get("lastVersionId"))) break;
            key = base + "-" + i;
        }
        Map<String, Object> p = profiles.get(key) == null ? new LinkedHashMap<String, Object>() : Json.object(profiles.get(key));
        SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT);
        iso.setTimeZone(TimeZone.getTimeZone("UTC"));
        String now = iso.format(new Date());
        if (!p.containsKey("created")) p.put("created", now);
        p.put("lastUsed", now); // the launcher preselects what was used last
        p.put("lastVersionId", id);
        if (!p.containsKey("name")) p.put("name", id);
        p.put("type", "custom");
        InputStream in = Setup.class.getResourceAsStream("/antimatter-icon-128.png");
        if (in != null) p.put("icon", "data:image/png;base64," + Base64.getEncoder().encodeToString(bytes(in)));
        profiles.put(key, p);
        all.put("profiles", profiles);
        if (!all.containsKey("version")) all.put("version", new Json.Number("3"));
        return all;
    }

    /** A Java new enough for this Minecraft: the one running this, or the one the launcher keeps for the game. */
    private Path java(int need) throws Problem {
        String exe = System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win") ? "java.exe" : "java";
        String spec = System.getProperty("java.specification.version");
        Path own = Paths.get(System.getProperty("java.home"), "bin", exe);
        if (Integer.parseInt(spec.startsWith("1.") ? spec.substring(2) : spec) >= need && Files.isRegularFile(own)) return own;
        List<Path> roots = new ArrayList<Path>();
        roots.add(mc.resolve(place.kind == Place.Kind.INSTANCES ? "java" : "runtime"));
        String local = System.getenv("LOCALAPPDATA");
        if (local != null) roots.add(Paths.get(local, "Packages", "Microsoft.4297127D64EC6_8wekyb3d8bbwe", "LocalCache", "Local", "runtime"));
        for (String v : new String[]{"ProgramFiles(x86)", "ProgramFiles"}) if (System.getenv(v) != null) roots.add(Paths.get(System.getenv(v), "Minecraft Launcher", "runtime"));
        roots.add(Paths.get("/usr/lib/jvm"));
        final Path[] best = new Path[1];
        for (Path r : roots) {
            if (!Files.isDirectory(r)) continue;
            List<Path> found = new ArrayList<Path>();
            find(r, exe, 8, found);
            for (Path j : found) {
                int v = major(j);
                if (v >= need && v < need + 8) return j;
            }
        }
        throw new Problem("Start Minecraft " + minecraft + " once in the Minecraft Launcher, so it gets the Java it needs. Then run this again.");
    }

    private static void find(Path dir, String exe, int depth, List<Path> out) {
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
            for (Path p : ds) {
                if (Files.isDirectory(p)) {
                    if (depth > 0) find(p, exe, depth - 1, out);
                } else if (p.getFileName().toString().equals(exe) && p.getParent().getFileName().toString().equals("bin")) {
                    out.add(p);
                }
            }
        } catch (IOException unreadable) {
            // not ours to look into
        }
    }

    /** From the "release" file every Java has next to its bin folder. */
    private static int major(Path java) {
        try {
            Properties p = new Properties();
            try (InputStream in = Files.newInputStream(java.getParent().resolveSibling("release"))) { p.load(in); }
            String v = p.getProperty("JAVA_VERSION", "0").replace("\"", "");
            return Integer.parseInt((v.startsWith("1.") ? v.substring(2) : v).split("[.\\-+_]")[0]);
        } catch (Exception e) {
            return 0;
        }
    }

    static boolean allowed(Object rules) {
        if (rules == null) return true;
        String os = System.getProperty("os.name").toLowerCase(Locale.ROOT);
        String me = os.contains("win") ? "windows" : os.contains("mac") ? "osx" : "linux";
        boolean ok = false;
        for (Object r : Json.list(rules)) {
            Map<String, Object> m = Json.object(r);
            Object on = m.get("os") == null ? null : Json.object(m.get("os")).get("name");
            if (on == null || on.equals(me)) ok = "allow".equals(m.get("action"));
        }
        return ok;
    }

    private void get(Object what, Path to) throws Exception {
        Map<String, Object> d = Json.object(what);
        download((String) d.get("url"), to, (String) d.get("sha1"));
    }

    private static void download(String url, Path to, String sha1) throws Exception {
        if (Files.isRegularFile(to) && sha1.equals(sha1(Files.readAllBytes(to)))) return;
        byte[] b = fetch(url);
        if (!sha1.equals(sha1(b))) throw new Problem("A download from Mojang arrived damaged. Please try again.");
        Files.createDirectories(to.getParent());
        Path part = to.resolveSibling(to.getFileName() + ".part");
        Files.write(part, b);
        move(part, to);
    }

    private static byte[] fetch(String url) throws Problem {
        if (!url.startsWith("https://") || !new HostCheck(url).mojang) throw new Problem("Unexpected download address: " + url);
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(30000);
            try (InputStream in = c.getInputStream()) { return bytes(in); }
        } catch (IOException e) {
            throw new Problem("Mojang's server could not be reached. Check the internet connection and try again.");
        }
    }

    /** Downloads come from Mojang's own servers or not at all. */
    private static final class HostCheck {
        final boolean mojang;
        HostCheck(String url) {
            String h = url.substring(8, url.indexOf('/', 8));
            mojang = h.endsWith(".mojang.com") || h.endsWith(".minecraft.net");
        }
    }

    static byte[] bytes(InputStream in) throws IOException {
        try {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[65536];
            for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
            return o.toByteArray();
        } finally {
            in.close();
        }
    }

    private static String text(Path f) throws IOException { return new String(Files.readAllBytes(f), UTF8); }

    private static void write(Path f, String s) throws IOException {
        Path part = f.resolveSibling(f.getFileName() + ".part");
        Files.write(part, s.getBytes(UTF8));
        move(part, f);
    }

    private static void move(Path from, Path to) throws IOException {
        Files.move(from, to, StandardCopyOption.REPLACE_EXISTING);
    }

    private static String sha1(byte[] b) throws Exception {
        StringBuilder s = new StringBuilder();
        for (byte x : MessageDigest.getInstance("SHA-1").digest(b)) s.append(String.format("%02x", x));
        return s.toString();
    }
}
