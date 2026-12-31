package ee.vance.antimatter.install;

import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.Charset;
import java.nio.file.*;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.*;

/**
 * Adds Antimatter to the Minecraft Launcher as its own version, or to Prism Launcher and MultiMC as an instance. Everything of Minecraft comes from the player's own
 * folder or, when missing, straight from Mojang; the patched game is made here, on this computer.
 */
final class Setup {
    interface Progress { void step(String text, int percent); }

    /** Asked while the Minecraft Launcher is open: true goes on although it is. */
    interface Patience { boolean goOn(String text); }

    static final Charset UTF8 = Charset.forName("UTF-8");
    private static final String MANIFEST = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";
    private static final String JAVA = "https://piston-meta.mojang.com/v1/products/java-runtime/2ec0cc96c44e5a76b9c8b7c39df7210883d12871/all.json";
    private static final String OS = System.getProperty("os.name").toLowerCase(Locale.ROOT);
    static final boolean WINDOWS = OS.contains("win") && !OS.contains("darwin"), MAC = OS.contains("mac") || OS.contains("darwin");

    /** A problem the player can do something about: the text is shown as it is. */
    static final class Problem extends Exception {
        Problem(String text) { super(text); }
    }

    final Place place;
    /** The Minecraft folder, or the instance: Antimatter's own files lie below it, in the folder the patcher runs in. */
    private final Path home, work;
    final String minecraft, version, id;
    private final Path self;
    private final Progress progress;

    /** An add-on (Antimatter Shaders) to install as well, or null. */
    Path addOn;
    /** Null: do not wait for the launcher to be closed. */
    Patience patience;

    Setup(Place place, Path self, Properties about, Progress progress) {
        this.place = place;
        this.self = self;
        this.minecraft = about.getProperty("minecraft");
        this.version = about.getProperty("version");
        this.id = "Antimatter " + minecraft;
        this.home = place.home(minecraft);
        this.work = place.work(minecraft);
        this.progress = progress;
    }

    private boolean mojang() { return place.kind == Place.Kind.MOJANG; }

    /** Whether there is something remove() takes away. An instance holds the player's worlds: only its launcher deletes that. */
    boolean removable() { return mojang() && Files.isDirectory(home.resolve("versions").resolve(id)); }

    /** What was not installed, for the player; empty when everything was. */
    private String left = "";

    String afterwards() {
        return left + (mojang() ? "Installed. Open the Minecraft Launcher, choose " + id + " next to Play and start it." : "Installed. Open " + place.name + " and start " + id + ".");
    }

    void run() throws Exception {
        if (mojang()) InstallFiles.profiles(home, id);
        else if (place.kind == Place.Kind.INSTANCES) InstallFiles.components(home, minecraft, false);
        try {
            install();
        } catch (AccessDeniedException e) {
            throw new Problem("This file or folder may not be changed:\n" + e.getFile() + "\nClose Minecraft and try again. If that does not help, check that the folder is not write protected.");
        } catch (FileSystemException e) {
            throw new Problem("This file could not be written:\n" + e.getFile() + "\nClose Minecraft, check that the disk is not full, and try again.");
        } finally {
            clear(work.resolve("java")); // only fetched for the installation
        }
    }

    private void install() throws Exception {
        if (place.kind == Place.Kind.NO_WAY) throw new Problem(place.advice(minecraft));
        if (!Files.isDirectory(place.folder)) throw new Problem("This folder does not exist. Start the Minecraft Launcher once, then try again.");
        if (WINDOWS && work.toString().length() > 240) throw new Problem("The name of this folder is too long for Windows. Choose one with a shorter path.");
        long room = Long.MAX_VALUE;
        try {
            room = Files.getFileStore(place.folder).getUsableSpace();
        } catch (IOException unknown) {
            // a drive that does not say
        }
        if (room < 400_000_000L) throw new Problem("The disk is nearly full. Antimatter needs about 400 MB while it installs.");
        progress.step("Checking Minecraft " + minecraft, 2);
        Files.createDirectories(work);
        Path jsonFile = place.vanillaJson(minecraft), jar = place.vanillaJar(minecraft);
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
        Map<String, Object> downloads = Json.object(json.get("downloads"));
        progress.step("Getting Minecraft " + minecraft, 6);
        get(downloads.get("client"), jar);
        Path names = null;
        if (downloads.get("client_mappings") != null) {
            names = work.resolve("names.txt");
            get(downloads.get("client_mappings"), names);
        }
        progress.step("Getting its libraries", 15);
        List<Path> libs = new ArrayList<Path>();
        List<Object> all = new ArrayList<Object>(Json.list(json.get("libraries")));
        int own = all.size();
        InputStream more = Setup.class.getResourceAsStream("/antimatter-libraries.json"); // libraries of Mojang's that later versions bring themselves
        if (more != null) all.addAll(Json.list(Json.read(new String(bytes(more), UTF8))));
        List<Object[]> wanted = new ArrayList<Object[]>();
        for (Object x : all) {
            Map<String, Object> l = Json.object(x);
            Object d = !allowed(l.get("rules")) || l.get("downloads") == null ? null : Json.object(l.get("downloads")).get("artifact");
            if (d == null) continue;
            Path p = place.libraries().resolve((String) Json.object(d).get("path")).normalize();
            if (!p.startsWith(place.libraries().normalize())) throw new Problem("Unexpected library: " + Json.object(d).get("path"));
            if (libs.contains(p)) continue;
            wanted.add(new Object[]{d, p});
            libs.add(p);
        }
        getAll(wanted, "Getting its libraries", 15, 45);
        Path java = java(Json.object(json.get("javaVersion")));

        progress.step("Adding Antimatter", 62);
        Path made = work.resolve("game.jar");
        // Both stay in the game folder: an add-on can come later, and a new version finds the add-ons again.
        Path core = work.resolve("antimatter.jar"), folder = work.resolve("addons");
        if (!same(self, core)) Files.copy(self, core, StandardCopyOption.REPLACE_EXISTING);
        Files.createDirectories(folder);
        if (addOn != null && addOnName(addOn) == null) throw new Problem("This file is not made for Minecraft " + minecraft + ":\n" + addOn.getFileName());
        if (addOn != null && !same(addOn, folder.resolve(addOnName(addOn)))) Files.copy(addOn, folder.resolve(addOnName(addOn)), StandardCopyOption.REPLACE_EXISTING);
        List<Path> addOns = new ArrayList<Path>();
        DirectoryStream<Path> found = Files.newDirectoryStream(folder, "*.jar");
        try {
            for (Path p : found) if (addOnName(p) != null) addOns.add(p);
        } finally {
            found.close();
        }
        if (!patch(java, core, addOns, libs, names, jar, made)) {
            // An add-on from another time does not fit this Antimatter: then Antimatter alone is worth more than nothing.
            if (addOns.isEmpty() || !patch(java, core, new ArrayList<Path>(), libs, names, jar, made)) throw new Problem("Adding Antimatter failed. Please send this file:\n" + work.resolve("install.log"));
            StringBuilder which = new StringBuilder();
            for (Path p : addOns) {
                which.append(which.length() == 0 ? "" : ", ").append(addOnFacts(p).getProperty("name", "An add-on"));
                move(p, p.resolveSibling(p.getFileName() + ".old"));
            }
            if (addOn != null) throw new Problem(which + " does not fit Antimatter " + version + ". Get the newest version of both.");
            left = which + " was left out, it is made for another version of Antimatter. Get its newest version and open that file. ";
        }

        progress.step("Adding it to the launcher", 96);
        if (mojang()) {
            version(made, json, all);
            quickStart(java, String.valueOf(Json.object(json.get("javaVersion")).get("component")), libs);
        } else Instances.write(place, minecraft, version, made, json, more == null ? null : all.subList(own, all.size()), icon());
        progress.step("Done", 100);
    }

    /** Makes the finished game in a Java of its own. */
    private boolean patch(Path java, Path core, List<Path> addOns, List<Path> libs, Path names, Path jar, Path made) throws Exception {
        // The class path needs a file: Windows allows no command line that long.
        StringBuilder cp = new StringBuilder(near(core));
        for (Path p : addOns) cp.append(File.pathSeparator).append(near(p));
        for (Path p : libs) cp.append(File.pathSeparator).append(near(p));
        Path args = work.resolve("patch.args");
        Files.write(args, ("-Dantimatter.patch=true\n-Dantimatter.gameDir=" + quoted(near(place.gameDir(minecraft))) + "\n-cp\n" + quoted(cp) + "\n").getBytes(Charset.forName(System.getProperty("sun.jnu.encoding", "UTF-8"))));
        List<String> cmd = new ArrayList<String>(Arrays.asList(java.toString(), "-XX:+IgnoreUnrecognizedVMOptions", "-XX:TieredStopAtLevel=1", "-XX:+UseSerialGC", "@" + near(args), "ee.vance.antimatter.install.Patcher",
                "--out", near(made), "--add", near(core)));
        for (Path p : addOns) cmd.addAll(Arrays.asList("--add", near(p)));
        if (names != null) cmd.addAll(Arrays.asList("--names", near(names)));
        cmd.add(near(jar));
        Process p = new ProcessBuilder(cmd).directory(work.toFile()).redirectErrorStream(true).redirectOutput(work.resolve("install.log").toFile()).start();
        p.getOutputStream().close();
        for (int k = 62; ; k = Math.min(94, k + 1)) {
            progress.step("Adding Antimatter", k);
            try {
                return p.exitValue() == 0;
            } catch (IllegalThreadStateException running) {
                Thread.sleep(150);
            }
        }
    }

    /** Mojang's launcher: a version of its own next to the others, and an entry in the list of installations. */
    private void version(Path made, Map<String, Object> json, List<Object> libraries) throws Exception {
        Path target = home.resolve("versions").resolve(id);
        waitForLauncher();
        InstallFiles.profiles(home, id);
        Files.createDirectories(target);
        try {
            move(made, target.resolve(id + ".jar"));
        } catch (FileSystemException inUse) {
            throw new Problem("Antimatter is still running. Close Minecraft and try again.");
        }
        Map<String, Object> mine = new LinkedHashMap<String, Object>(json);
        mine.put("id", id);
        mine.put("mainClass", "ee.vance.antimatter.plain.PlainMain");
        mine.put("type", "release");
        mine.put("libraries", libraries);
        // Without these the launcher would put Mojang's jar back in place of the patched one.
        mine.remove("downloads");
        if (mine.get("arguments") != null) {
            Map<String, Object> a = new LinkedHashMap<String, Object>(Json.object(mine.get("arguments")));
            List<Object> jvm = new ArrayList<Object>(Json.list(a.get("jvm")));
            jvm.add(0, "-Dantimatter.version=" + version);
            if (ClassArchive.known()) jvm.addAll(1, ClassArchive.flags("${library_directory}/../antimatter/" + minecraft + "/classes.jsa"));
            a.put("jvm", jvm);
            mine.put("arguments", a);
        }
        write(target.resolve(id + ".json"), Json.write(mine));
        try {
            boolean any = false;
            for (String n : new String[]{"launcher_profiles.json", "launcher_profiles_microsoft_store.json"}) any |= profile(home.resolve(n));
            if (!any) write(home.resolve("launcher_profiles.json"), Json.write(withProfile(new LinkedHashMap<String, Object>())));
        } catch (IOException | Problem listLeftAlone) {
            throw new Problem("Antimatter is installed, but the launcher's list could not be changed. In the launcher open Installations, press New installation and choose the version " + id + ".");
        }
    }

    /**
     * The classes of the finished game in one file that Java maps at the start, with the class path and the flags the launcher will use.
     * It only makes the start quicker: when it cannot be made here, the game does it after it was played for the first time.
     */
    private void quickStart(Path java, String component, List<Path> libs) throws InterruptedException {
        if (!ClassArchive.known()) return;
        progress.step("Preparing quick starts", 97);
        try {
            for (String old : new String[]{"classes.jsa", "classes.tried", "classes.made"}) Files.deleteIfExists(work.resolve(old));
            Path game = home.resolve("versions").resolve(id).resolve(id + ".jar");
            Map<String, Object> mine = Json.object(Json.read(text(game.resolveSibling(id + ".json"))));
            List<String> flags = new ArrayList<String>();
            for (String group : new String[]{"default-user-jvm", "jvm"}) for (Object f : Instances.flags(mine, group)) flags.add((String) f);
            List<Path> path = new ArrayList<Path>();
            for (Path p : libs) path.add(p.toAbsolutePath());
            path.add(game.toAbsolutePath());
            // Only the very same build of Java takes the file: the launcher's own, if it is here already.
            List<Path> launchers = new ArrayList<Path>();
            for (Path r : place.javas()) if (Files.isDirectory(r.resolve(component))) find(r.resolve(component), WINDOWS ? "java.exe" : "java", 8, launchers);
            for (Path j : launchers) if (starts(j)) java = j;
            String wrong = ClassArchive.make(java, flags, path, work.resolve("classes.jsa"), work);
            if (wrong != null) write(work.resolve("classes.made"), wrong);
        } catch (IOException | RuntimeException e) {
            // the first start is as long as ever
        }
    }

    /** An open launcher writes its own list over ours when it closes. */
    private void waitForLauncher() throws InterruptedException {
        while (patience != null && launcherOpen() && !patience.goOn("The Minecraft Launcher is open. Close it, then this goes on by itself.")) Thread.sleep(700);
    }

    /** Takes everything out that the installation added. Worlds, settings and other versions stay. */
    void remove() throws Exception {
        if (!mojang()) throw new Problem("Use the launcher to remove this instance.");
        if (!removable()) throw new Problem("No Antimatter installation was found here.");
        InstallFiles.profiles(home, id);
        waitForLauncher();
        try {
            Path target = home.resolve("versions").resolve(id);
            Files.deleteIfExists(target.resolve(id + ".jar"));
            Files.deleteIfExists(target.resolve(id + ".json"));
            File[] remaining = target.toFile().listFiles();
            if (remaining != null && remaining.length == 0) Files.delete(target);
            if (Files.exists(target.resolve(id + ".jar"))) throw new Problem("Antimatter is still running. Close Minecraft and try again.");
            clear(work);
            for (String n : new String[]{"launcher_profiles.json", "launcher_profiles_microsoft_store.json"}) {
                Path f = home.resolve(n);
                if (!Files.isRegularFile(f)) continue;
                Map<String, Object> all = launcherList(f);
                if (InstallFiles.remove(Json.object(all.get("profiles")), minecraft, id)) write(f, Json.write(all));
            }
            File[] rest = work.getParent().toFile().listFiles();
            if (rest != null && rest.length == 0) Files.delete(work.getParent());
        } catch (FileSystemException e) {
            throw new Problem("This file could not be changed:\n" + e.getFile() + "\nClose Minecraft and the launcher and try again.");
        }
    }

    /** Deletes a folder of ours as far as nothing in it is in use. Links are taken away, never followed. */
    private static void clear(Path p) {
        if (Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)) {
            try (DirectoryStream<Path> all = Files.newDirectoryStream(p)) {
                for (Path x : all) clear(x);
            } catch (IOException | DirectoryIteratorException unreadable) {
                return;
            }
        }
        try {
            Files.deleteIfExists(p);
        } catch (IOException inUse) {
            // stays until the next time
        }
    }

    /** Whether Mojang's launcher runs, as far as the system tells. */
    static boolean launcherOpen() {
        try {
            Process p = new ProcessBuilder(WINDOWS ? new String[]{"tasklist", "/fo", "csv", "/nh"} : new String[]{"ps", "-axo", "comm="}).redirectErrorStream(true).start();
            p.getOutputStream().close();
            for (String l : new String(bytes(p.getInputStream()), "ISO-8859-1").toLowerCase(Locale.ROOT).split("\\R")) if (isLauncher(l.trim())) return true;
        } catch (IOException noSuchTool) {
            // then the text in the window has to do
        }
        return false;
    }

    /** A line of tasklist ("Name.exe","123",...) or of ps. */
    static boolean isLauncher(String l) {
        return l.startsWith("\"minecraftlauncher.exe\"") || l.startsWith("\"minecraft.exe\"") || l.startsWith("minecraft-launc") || l.endsWith("/minecraft-launcher") || l.contains("minecraft") && l.endsWith("/macos/launcher");
    }

    private static boolean same(Path a, Path b) throws IOException { return Files.exists(b) && Files.isSameFile(a, b); }

    /** The file name an add-on for this Minecraft version is kept under, or null when the file is something else. */
    private String addOnName(Path jar) throws IOException {
        Properties p = addOnFacts(jar);
        return minecraft.equals(p.getProperty("minecraft")) && String.valueOf(p.getProperty("id")).matches("[a-z0-9_]+") ? p.getProperty("id") + ".jar" : null;
    }

    /** What an add-on says about itself, empty when the file is something else. */
    private static Properties addOnFacts(Path jar) throws IOException {
        Properties p = new Properties();
        java.util.zip.ZipFile z = new java.util.zip.ZipFile(jar.toFile());
        try {
            for (Enumeration<? extends java.util.zip.ZipEntry> e = z.entries(); e.hasMoreElements(); ) {
                java.util.zip.ZipEntry x = e.nextElement();
                if (!x.getName().startsWith("antimatter-addons/") || !x.getName().endsWith(".properties")) continue;
                InputStream in = z.getInputStream(x);
                p.load(in);
                in.close();
                break;
            }
        } finally {
            z.close();
        }
        return p;
    }

    /**
     * Java on Windows reads its command line and argument files in the PC's old character set, where a user name in other
     * letters is lost. Seen from the folder the patcher runs in, all files have plain names; only another drive needs the full one.
     */
    private String near(Path p) throws IOException {
        Path a = work.toRealPath(), b = Files.exists(p) ? p.toRealPath() : p.getParent().toRealPath().resolve(p.getFileName());
        return !a.getRoot().equals(b.getRoot()) ? b.toString() : a.equals(b) ? "." : a.relativize(b).toString();
    }

    private static String quoted(Object path) { return '"' + path.toString().replace("\\", "\\\\") + '"'; }

    /** Adds or renews Antimatter's entry; every other entry stays as it is and the old file is kept next to it. */
    private boolean profile(Path f) throws IOException, Problem {
        if (!Files.isRegularFile(f)) return false;
        Map<String, Object> all = launcherList(f);
        Files.copy(f, f.resolveSibling(f.getFileName() + ".before-antimatter"), StandardCopyOption.REPLACE_EXISTING);
        write(f, Json.write(withProfile(all)));
        return true;
    }

    private static byte[] icon() throws IOException {
        InputStream in = Setup.class.getResourceAsStream("/antimatter-icon-128.png");
        return in == null ? null : bytes(in);
    }

    private static Map<String, Object> launcherList(Path f) throws IOException, Problem {
        try {
            return Json.object(Json.read(text(f)));
        } catch (RuntimeException e) {
            throw new Problem("The launcher's list of versions could not be read, so nothing in it was changed:\n" + f);
        }
    }

    private Map<String, Object> withProfile(Map<String, Object> all) throws IOException {
        Map<String, Object> profiles = all.get("profiles") == null ? new LinkedHashMap<String, Object>() : Json.object(all.get("profiles"));
        String key = InstallFiles.key(profiles, minecraft, id);
        Map<String, Object> p = profiles.get(key) == null ? new LinkedHashMap<String, Object>() : Json.object(profiles.get(key));
        SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT);
        iso.setTimeZone(TimeZone.getTimeZone("UTC"));
        String now = iso.format(new Date());
        if (!p.containsKey("created")) p.put("created", now);
        p.put("lastUsed", now); // the launcher preselects what was used last
        p.put("lastVersionId", id);
        if (!p.containsKey("name")) p.put("name", id);
        p.put("type", "custom");
        byte[] icon = icon();
        if (icon != null) p.put("icon", "data:image/png;base64," + Base64.getEncoder().encodeToString(icon));
        profiles.put(key, p);
        all.put("profiles", profiles);
        if (!all.containsKey("version")) all.put("version", new Json.Number("3"));
        return all;
    }

    /** The Java this Minecraft needs: the one running this, the one the launcher keeps for the game, or fetched from Mojang for this installation. */
    private Path java(Map<String, Object> wanted) throws Exception {
        int need = Integer.parseInt(String.valueOf(wanted.get("majorVersion")));
        String exe = WINDOWS ? "java.exe" : "java", spec = System.getProperty("java.specification.version");
        Path own = Paths.get(System.getProperty("java.home"), "bin", exe);
        if (spec.equals(String.valueOf(need)) && Files.isRegularFile(own)) return own;
        List<Path> roots = new ArrayList<Path>();
        roots.addAll(place.javas());
        String local = System.getenv("LOCALAPPDATA");
        if (local != null) roots.add(Paths.get(local, "Packages", "Microsoft.4297127D64EC6_8wekyb3d8bbwe", "LocalCache", "Local", "runtime"));
        for (String v : new String[]{"ProgramFiles(x86)", "ProgramFiles"}) if (System.getenv(v) != null) roots.add(Paths.get(System.getenv(v), "Minecraft Launcher", "runtime"));
        if (!WINDOWS) roots.add(Paths.get(MAC ? "/Library/Java/JavaVirtualMachines" : "/usr/lib/jvm"));
        List<Path> found = new ArrayList<Path>();
        for (Path r : roots) if (Files.isDirectory(r)) find(r, exe, 8, found);
        for (Path j : found) if (major(j) == need && starts(j)) return j;
        return fetchJava(String.valueOf(wanted.get("component")), exe);
    }

    /** Half fetched ones and those for another processor do not. */
    private static boolean starts(Path java) throws InterruptedException {
        try {
            Process p = new ProcessBuilder(java.toString(), "-version").redirectErrorStream(true).start();
            p.getOutputStream().close();
            bytes(p.getInputStream());
            return p.waitFor() == 0;
        } catch (IOException no) {
            return false;
        }
    }

    /** What the launcher would fetch at the first start of this Minecraft, without the licence texts nobody reads here. */
    private Path fetchJava(String component, String exe) throws Exception {
        progress.step("Getting Java from Mojang", 60);
        String arch = System.getProperty("os.arch").toLowerCase(Locale.ROOT);
        boolean arm = arch.contains("aarch64") || arch.contains("arm64");
        String platform = WINDOWS ? arm ? "windows-arm64" : "windows-x64" : MAC ? arm ? "mac-os-arm64" : "mac-os" : "linux";
        Object all = Json.object(Json.read(new String(fetch(JAVA), UTF8))).get(platform);
        List<Object> builds = all == null || Json.object(all).get(component) == null ? new ArrayList<Object>() : Json.list(Json.object(all).get(component));
        if (builds.isEmpty() || !WINDOWS && !MAC && arm) throw new Problem("Start Minecraft " + minecraft + " once in the Minecraft Launcher, so it gets the Java it needs. Then run this again.");
        Map<String, Object> m = Json.object(Json.object(builds.get(0)).get("manifest"));
        byte[] list = fetch((String) m.get("url"));
        if (!m.get("sha1").equals(sha1(list))) throw new Problem("A download from Mojang arrived damaged. Please try again.");
        Path to = work.resolve("java");
        List<Object[]> wanted = new ArrayList<Object[]>();
        List<Path> programs = new ArrayList<Path>();
        Path java = null;
        for (Map.Entry<String, Object> e : Json.object(Json.object(Json.read(new String(list, UTF8))).get("files")).entrySet()) {
            Map<String, Object> f = Json.object(e.getValue());
            Path file = to.resolve(e.getKey()).normalize();
            if (!file.startsWith(to) || !"file".equals(f.get("type")) || ("/" + e.getKey()).contains("/legal/")) continue;
            wanted.add(new Object[]{Json.object(f.get("downloads")).get("raw"), file});
            if (Boolean.TRUE.equals(f.get("executable"))) programs.add(file);
            if (e.getKey().endsWith("bin/" + exe)) java = file;
        }
        getAll(wanted, "Getting Java from Mojang", 60, 12);
        for (Path p : programs) p.toFile().setExecutable(true);
        if (java != null && !Charset.forName(System.getProperty("sun.jnu.encoding", "UTF-8")).newEncoder().canEncode(java.toString()))
            throw new Problem("Java cannot start from this folder, because its name has letters that the language set in Windows does not know:\n" + to);
        if (java == null || !starts(java)) throw new Problem("Start Minecraft " + minecraft + " once in the Minecraft Launcher, so it gets the Java it needs. Then run this again.");
        return java;
    }

    private static void find(Path dir, String exe, int depth, List<Path> out) {
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
            for (Path p : ds) {
                if (Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)) {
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
        String me = WINDOWS ? "windows" : MAC ? "osx" : "linux";
        boolean ok = false;
        for (Object r : Json.list(rules)) {
            Map<String, Object> m = Json.object(r);
            Object on = m.get("os") == null ? null : Json.object(m.get("os")).get("name");
            if (on == null || on.equals(me)) ok = "allow".equals(m.get("action"));
        }
        return ok;
    }

    private static final java.util.concurrent.atomic.AtomicLong arrived = new java.util.concurrent.atomic.AtomicLong();

    /** Several at once: a hundred small files one after the other take minutes on a slow line. */
    private void getAll(List<Object[]> wanted, final String text, final int from, final int span) throws Exception {
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(8);
        try {
            List<java.util.concurrent.Future<Object>> all = new ArrayList<java.util.concurrent.Future<Object>>();
            long size = 1;
            for (final Object[] w : wanted) {
                size += Long.parseLong(String.valueOf(Json.object(w[0]).get("size")));
                all.add(pool.submit(() -> { get(w[0], (Path) w[1]); return null; }));
            }
            arrived.set(0);
            for (int i = 0; i < all.size(); ) {
                try {
                    all.get(i).get(200, java.util.concurrent.TimeUnit.MILLISECONDS);
                    i++;
                } catch (java.util.concurrent.TimeoutException loading) {
                    long n = Math.min(arrived.get(), size);
                    progress.step(text + ", " + n / 1000000 + " of " + size / 1000000 + " MB", from + (int) (span * n / size));
                }
            }
        } catch (java.util.concurrent.ExecutionException e) {
            throw e.getCause() instanceof Exception ? (Exception) e.getCause() : e;
        } finally {
            pool.shutdownNow();
        }
    }

    private static void get(Object what, Path to) throws Exception {
        Map<String, Object> d = Json.object(what);
        if (!download((String) d.get("url"), to, (String) d.get("sha1"))) arrived.addAndGet(Long.parseLong(String.valueOf(d.get("size"))));
    }

    /** False when it is there already. Straight to the disk: the Java that opens this window may be an old one with 256 MB of memory. */
    private static boolean download(String url, Path to, String sha1) throws Exception {
        if (Files.isRegularFile(to) && sha1.equals(sha1(to))) return false;
        Files.createDirectories(to.getParent());
        Path part = to.resolveSibling(to.getFileName() + ".part");
        fetch(url, part);
        if (!sha1.equals(sha1(part))) {
            clear(part);
            throw new Problem("A download from Mojang arrived damaged. Please try again.");
        }
        move(part, to);
        return true;
    }

    private static byte[] fetch(String url) throws Exception { return fetch(url, null); }

    /** Into the file, or returned when there is none. */
    private static byte[] fetch(String url, Path to) throws Exception {
        if (!mojangs(url)) throw new Problem("Unexpected download address: " + url);
        for (int i = 1; ; i++) {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                c.setConnectTimeout(15000);
                c.setReadTimeout(30000);
                try (InputStream in = c.getInputStream()) {
                    if (to == null) return bytes(in);
                    try (OutputStream out = Files.newOutputStream(to)) {
                        byte[] b = new byte[65536];
                        for (int n; (n = in.read(b)) > 0; arrived.addAndGet(n)) out.write(b, 0, n);
                    }
                    return null;
                }
            } catch (FileSystemException disk) {
                throw disk;
            } catch (IOException e) {
                if (i == 3) throw new Problem("Mojang's server could not be reached. Check the internet connection and try again.");
                pause(i * 500);
            }
        }
    }

    /** Downloads come from Mojang's own servers or not at all. */
    static boolean mojangs(String url) throws IOException {
        URL u = new URL(url);
        String host = u.getHost().toLowerCase(Locale.ROOT);
        return u.getProtocol().equals("https") && u.getUserInfo() == null && (host.endsWith(".mojang.com") || host.endsWith(".minecraft.net"));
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

    /** On Windows a virus scanner looks into every new file and keeps it for a moment; nobody may rename or replace it meanwhile. */
    private static void move(Path from, Path to) throws IOException {
        for (int i = 1; ; i++) {
            try {
                Files.move(from, to, StandardCopyOption.REPLACE_EXISTING);
                return;
            } catch (NoSuchFileException gone) {
                throw gone;
            } catch (FileSystemException busy) {
                if (i == 12) throw busy;
                pause(i * 60);
            }
        }
    }

    private static void pause(int ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static String sha1(byte[] b) throws Exception { return sha1(new ByteArrayInputStream(b)); }

    private static String sha1(Path f) throws Exception { return sha1(Files.newInputStream(f)); }

    private static String sha1(InputStream from) throws Exception {
        MessageDigest d = MessageDigest.getInstance("SHA-1");
        try (InputStream in = from) {
            byte[] b = new byte[65536];
            for (int n; (n = in.read(b)) > 0; ) d.update(b, 0, n);
        }
        StringBuilder s = new StringBuilder();
        for (byte x : d.digest()) s.append(String.format("%02x", x));
        return s.toString();
    }
}
