package antimatter.build;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Builds one edition out of a folder that {@link Parts} has put together:
 * <pre>
 * edition.json   which Minecraft, which mod loader, which Java
 * src/main       Antimatter
 * src/game       classes of Minecraft that Antimatter brings in its own version (older versions only)
 * src/shim       small stand-ins for loader types the code is written against
 * src/real       the few files that use the loader's own types under those names: compiled first (NeoForge only)
 * src/late       what needs the loader's own types and Antimatter: compiled last (NeoForge only)
 * src/early      the first window, from before the game's classes: compiled alone, goes around the mod (NeoForge only)
 * src/installer  the double-click installer (edition without a mod loader only)
 * names.txt      what this version of Minecraft calls differently from the names in the code
 * rules.txt      the members of Minecraft that are opened, and what is added to its classes
 * beside.txt     what stands back next to other mods that patch Minecraft's vertex classes (older versions with a loader)
 * tools          programs that work on classes and names
 * </pre>
 */
public final class Edition {
    static final String BASE = "rip/antimatter/";
    private static final String INSTALL = "rip.antimatter.install.";
    private final Path root, out, resources, rules;
    private final Map<String, Object> about;
    private final String minecraft, loaderName, release, version;
    private final Tools tools;
    private final Downloads downloads;
    private final Consumer<String> say;

    private Edition(Path root, Path downloads, Path java, Consumer<String> say) {
        this.root = root;
        this.say = say;
        out = Tools.make(root.resolve("build"));
        resources = root.resolve("src/main/resources");
        rules = root.resolve("rules.txt");
        about = Json.read(root.resolve("edition.json"));
        minecraft = about.get("minecraft").toString();
        loaderName = about.get("loader").toString();
        release = about.get("java").toString();
        version = about.get("version").toString();
        tools = new Tools(java);
        this.downloads = new Downloads(downloads, tools, say);
    }

    /**
     * @param root      the folder of the edition
     * @param downloads where Minecraft and the tools are kept, for all editions together
     * @param java      the JDK that this version of Minecraft needs
     * @return the finished jar
     */
    public static Path build(Path root, Path downloads, Path java, Consumer<String> say) {
        return new Edition(root, downloads, java, say).build();
    }

    private Path build() {
        // ---- Minecraft, in the names the code uses, with the opened members
        List<Path> asm = downloads.asm(), remapper = downloads.remapper();
        Downloads.Minecraft game = downloads.minecraft(minecraft);
        List<Path> libraries = game.libraries(), first = new ArrayList<>();
        for (String n : List.of("Augment", "Shape", "Rename", "Jars")) {
            Path own = root.resolve("src/main/java/" + BASE + "install/" + n + ".java");
            first.add(Files.exists(own) ? own : root.resolve("tools/install/" + n + ".java"));
        }
        Path install = tools.javac(out.resolve("tool"), asm, first, "17");
        Path programs = tools.javac(out.resolve("tools"), remapper, list(root.resolve("tools"), ".java"), "21");
        Path named = out.resolve("minecraft-named.jar"), scrambled = out.resolve("names-used.txt"), names = root.resolve("names.txt");
        boolean same = game.names() == null || loaderName.equals("neoforge"); // NeoForge's game has Minecraft's real names, and since 26.1 every Minecraft has them
        if (game.names() == null) named = game.client();
        else if (same) named = null; // the loader brings it
        else tools.java(with(install, asm), INSTALL + "Rename", game.names(), game.client(), "--table", Files.exists(names) ? names : Tools.write(out.resolve("none.txt"), ""), named, scrambled);

        String mixinName = about.get("mixin").toString();
        Path mixin = mixinName.startsWith("sponge-mixin") ? downloads.maven(Downloads.FABRIC, "net.fabricmc:" + mixinName) : downloads.maven(Downloads.FORGE, mixinName);
        Path extras = downloads.maven(Downloads.CENTRAL, "io.github.llamalad7:mixinextras-common:" + about.get("mixinextras"));
        List<Path> with = all(List.of(mixin, extras), asm, List.of(downloads.maven(Downloads.CENTRAL, "com.google.code.findbugs:jsr305:3.0.2"),
                downloads.maven(Downloads.CENTRAL, "org.jspecify:jspecify:1.0.0"), downloads.maven(Downloads.CENTRAL, "org.jetbrains:annotations:24.1.0")));

        Loader loader = switch (loaderName) {
            case "none" -> null;
            case "fabric" -> new Loader.Fabric(about, downloads);
            case "neoforge" -> new Loader.NeoForge(about, downloads);
            default -> throw new IllegalStateException("no such loader: " + loaderName);
        };
        List<Path> loaderJars = loader == null ? List.of() : loader.jars();
        Path tiny = out.resolve("names.tiny");
        if (loader != null && same) {
            Tools.write(tiny, "tiny\t2\t0\tnamed\tintermediary\n");
            Path changed = loader.game(out.resolve("minecraft-" + loaderName + ".jar"));
            if (changed != null) named = changed; // the code is compiled against the game as the loader changes it
        } else if (loader != null) Tools.write(tiny, String.join("\n", table(loader.names(), scrambled)) + "\n");
        if (named == null) throw new IllegalStateException(loaderName + " has no game of its own");
        Path prepared = out.resolve("minecraft-prepared.jar");
        tools.java(with(install, asm), INSTALL + "Augment", rules, named, prepared);

        // ---- Antimatter
        List<Path> sources = new ArrayList<>();
        for (String d : List.of("main", "game", "shim")) sources.addAll(Tools.files(root.resolve("src/" + d + "/java"), ".java"));
        List<Path> below = all(List.of(prepared), loaderJars, with, libraries), real = List.of();
        if (Files.exists(root.resolve("src/real"))) real = List.of(tools.javac(out.resolve("real"), below, Tools.files(root.resolve("src/real/java"), ".java"), release));
        Path classes = tools.javac(out.resolve("classes"), all(real, below), sources, release);
        // What the build of an add-on (Antimatter Shaders) asks for.
        Tools.write(out.resolve("addon.json"), Json.write(map("loader", loaderName, "minecraft", minecraft, "java", release, "compile", text(all(List.of(classes), real, below)),
                "move", text(with(programs, asm)), "remap", text(with(programs, remapper)), "classes", classes.toString(),
                "names", out.resolve("names-all.tiny").toString(), "named", out.resolve("classes-named.jar").toString())));
        Path moved = out.resolve("moved"), rulesMoved = out.resolve("rules.txt");
        Tools.delete(moved);
        Tools.copy(rules, rulesMoved);
        tools.java(with(programs, asm), "Move", classes, classes, moved, rulesMoved); // the stand-ins get a package of ours
        for (Path d : real) Tools.copyAll(d, moved);
        if (Files.exists(root.resolve("src/late"))) Tools.copyAll(tools.javac(out.resolve("late"), all(List.of(moved), below), Tools.files(root.resolve("src/late/java"), ".java"), release), moved);

        Map<String, Object> patches = new LinkedHashMap<>(Json.read(resources.resolve("antimatter.mixins.json"))), plain = loader == null ? map() : map("plugin", "rip.antimatter.platform.PlainPlugin");
        patches.put("compatibilityLevel", "JAVA_" + release);
        plain.putAll(map("required", true, "minVersion", "0.8.5", "package", "rip.antimatter.plain.mixin", "compatibilityLevel", "JAVA_" + release, "injectors", map("defaultRequire", 1),
                "client", list(moved.resolve(BASE + "plain/mixin"), ".class").stream().map(f -> stem(f.getFileName().toString())).filter(n -> n.endsWith("Mixin") || n.endsWith("Access")).sorted().toList()));

        if (loader == null) return installer(moved, patches, plain, mixin, extras, asm, rulesMoved);

        // ---- the loader's names, and its description of a mod
        Map<String, String> known = new HashMap<>();
        if (same) Jar.names(prepared).stream().filter(n -> n.endsWith(".class")).forEach(n -> known.put(stem(n), stem(n)));
        else for (String l : Tools.lines(tiny)) if (l.startsWith("c\t")) known.put(l.split("\t")[1], l.split("\t")[2]);
        List<String> replaced = new ArrayList<>(), fresh = new ArrayList<>();
        for (String top : List.of("com/mojang", "net/minecraft")) for (Path f : Tools.files(moved.resolve(top), ".class")) {
            String n = stem(Tools.name(moved, f));
            (known.containsKey(n) ? replaced : fresh).add(n);
        }
        StringBuilder more = new StringBuilder(Tools.read(tiny));
        for (String g : fresh) more.append("c\t").append(g).append('\t').append(ours(g)).append('\n');
        Path allNames = Tools.write(out.resolve("names-all.tiny"), more.toString()), strings = out.resolve("table.txt"), running = out.resolve("rules-running.txt"), opened = out.resolve("rules.list");
        if (same) Tools.write(strings, "");
        else tools.java(with(programs, asm), "Strings", allNames, moved, strings);
        List<String> shapes = words(tools.java(all(List.of(programs, classes), asm), "ShapeList"));
        tools.java(with(programs, asm), "Rules", allNames, rulesMoved, prepared, moved, running, opened,
                shapes.isEmpty() && replaced.isEmpty() ? List.of() : List.of(String.join(",", Stream.concat(shapes.stream(), replaced.stream()).toList()), named));
        Path raw = out.resolve("classes-named.jar"), done = out.resolve("classes-running.jar");
        try (Jar jar = new Jar(raw)) {
            for (Path f : Tools.files(moved, ".class")) jar.put(Tools.name(moved, f), Tools.bytes(f));
        }
        Tools.delete(done);
        if (same && fresh.isEmpty()) Tools.copy(raw, done);
        else tools.java(with(programs, remapper), "Remap", allNames, raw, done, below);
        if (!replaced.isEmpty() || !fresh.isEmpty()) {
            Path withGame = out.resolve("classes-game.jar");
            tools.java(with(programs, asm), "Game", done, withGame, replaced.isEmpty() ? "-" : String.join(",", replaced.stream().map(known::get).toList()), fresh.isEmpty() ? "-" : String.join(",", fresh.stream().map(Edition::ours).toList()));
            done = withGame;
        }
        Path shape = out.resolve("shape.txt");
        if (!shapes.isEmpty()) {
            List<Path> pairs = new ArrayList<>();
            for (Path a : List.of(named, prepared)) {
                String n = pairs.isEmpty() ? "a" : "b";
                Path x = out.resolve("shape-" + n + ".jar"), y = out.resolve("shape-" + n + "-running.jar");
                tools.java(with(programs, asm), "Pairs", "pick", x, a, shapes);
                Tools.delete(y);
                tools.java(with(programs, remapper), "Remap", allNames, x, y, a, libraries);
                pairs.addAll(List.of(x, y));
            }
            tools.java(with(programs, asm), "Pairs", allNames, pairs, shape);
        }

        Path file = out.resolve("antimatter-" + loaderName + "-" + minecraft + "-" + version + ".jar");
        try (Jar jar = new Jar(file)) {
            loader.describe(jar);
            List<String> order = new ArrayList<>(Jar.names(done));
            order.sort(null);
            Map<String, byte[]> inside = new HashMap<>();
            Jar.each(done, n -> true, inside::put);
            for (String n : order) jar.put(n, inside.get(n));
            Path early = resources.resolve(FIRST_USE);
            boolean translate = !same && Files.exists(early);
            if (translate) jar.folder(resources, "antimatter.mixins.json", FIRST_USE);
            else jar.folder(resources, "antimatter.mixins.json");
            if (translate) jar.put(FIRST_USE, firstUse(Tools.lines(early), known));
            lists(jar, patches, plain);
            jar.put("antimatter-rules.mixins.json", Json.write(map("required", true, "minVersion", "0.8.5", "package", "rip.antimatter.mixin.rules", "plugin", "rip.antimatter.platform.RulesPlugin",
                    "compatibilityLevel", "JAVA_" + release, "client", words(Tools.read(opened)))));
            jar.put("antimatter-rules.txt", Tools.read(running));
            jar.put("antimatter-names.txt", Tools.read(strings));
            if (!shapes.isEmpty()) jar.put("antimatter-shape.txt", Tools.read(shape));
            Path beside = root.resolve("beside.txt");
            if (Files.exists(beside)) {
                List<String> back = new ArrayList<>(Tools.lines(beside).stream().filter(l -> !l.isEmpty() && l.charAt(0) != '#').toList());
                for (String c : replaced) back.add("class " + known.get(c));
                for (String c : shapes) back.add("outline " + known.getOrDefault(c, c));
                jar.put("antimatter-beside.txt", String.join("\n", back) + "\n");
            }
        }
        if (Files.exists(root.resolve("src/early")) && loader instanceof Loader.NeoForge neo) {
            Path mod = out.resolve("antimatter-mod.jar"), early = tools.javac(out.resolve("early"), all(loaderJars, with, libraries), Tools.files(root.resolve("src/early/java"), ".java"), release);
            Tools.copy(file, mod);
            try (Jar jar = new Jar(file)) {
                neo.wrap(jar, Tools.bytes(mod), mod, early, moved, resources);
            }
        }
        return file;
    }

    /** The edition without a mod loader patches the player's own copy of Minecraft, so it carries Mixin with it. */
    private Path installer(Path moved, Map<String, Object> patches, Map<String, Object> plain, Path mixin, Path extras, List<Path> asm, Path rulesMoved) {
        Path installer = tools.javac(out.resolve("installer"), List.of(), Tools.files(root.resolve("src/installer/java"), ".java"), "8"), names = root.resolve("names.txt");
        Path file = out.resolve("antimatter-" + minecraft + "-" + version + "-standalone.jar");
        try (Jar jar = new Jar(file)) {
            // Mixin reads the version of ASM from here.
            jar.put("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\nMain-Class: " + INSTALL + "Installer\nMulti-Release: false\n\nName: org/objectweb/asm/\nImplementation-Version: 9.10.1\n\n");
            for (Path folder : List.of(moved, installer, resources)) jar.folder(folder, "antimatter.mixins.json");
            lists(jar, patches, plain);
            jar.put("antimatter-rules.txt", Tools.read(rulesMoved));
            if (Files.exists(names)) jar.put("antimatter-names.txt", Tools.read(names));
            jar.put("antimatter-install.properties", "minecraft=" + minecraft + "\nversion=" + version + "\n");
            for (Path t : all(asm, List.of(mixin, extras))) Jar.each(t, Edition::carried, (n, data) -> {
                String low = n.toLowerCase(java.util.Locale.ROOT);
                if (low.contains("license") || low.contains("notice")) jar.put("META-INF/licenses/" + stem(t.getFileName().toString()) + "-" + n.substring(n.lastIndexOf('/') + 1), data);
                else if (n.endsWith(".class") || n.endsWith(".json")) jar.put(n, data);
            });
        }
        return file;
    }

    private static boolean carried(String n) {
        if (n.endsWith("MANIFEST.MF") || n.startsWith("META-INF/services") || n.toLowerCase(java.util.Locale.ROOT).endsWith("module-info.class") || n.startsWith("org/spongepowered/tools/")) return false;
        return !((n.startsWith("org/spongepowered/asm/service/m") || n.startsWith("org/spongepowered/asm/launch/Mixin")) && n.contains("odlauncher"));
    }

    private static void lists(Jar jar, Map<String, Object> patches, Map<String, Object> plain) {
        jar.put("antimatter.mixins.json", Json.write(patches));
        jar.put("antimatter-plain.mixins.json", Json.write(plain));
    }

    private static final Pattern TYPE = Pattern.compile("L([^;]+);");

    /** A table from our names to those of the loader's game. {@code scrambled}: what Rename has written down, our names by Mojang's scrambled ones. */
    private static List<String> table(List<Loader.Name> rows, Path scrambled) {
        Map<String, String> classes = new HashMap<>();
        Map<String, Map<String, String>> members = new HashMap<>();
        Map<String, String> now = null;
        for (String l : Tools.lines(scrambled)) {
            String[] p = l.split(" ");
            switch (p[0]) {
                case "c" -> {
                    classes.put(p[1], p[2]);
                    members.put(p[1], now = new HashMap<>());
                }
                case "f" -> now.put("f" + p[1], p[2]);
                case "m" -> now.put("m" + p[1] + p[2], p[3]);
                default -> {
                }
            }
        }
        List<String> to = new ArrayList<>(List.of("tiny\t2\t0\tnamed\tintermediary"));
        now = Map.of();
        for (Loader.Name n : rows) {
            if (n.kind() == 'c') {
                now = members.getOrDefault(n.scrambled(), Map.of());
                to.add("c\t" + classes.getOrDefault(n.scrambled(), n.scrambled()) + "\t" + n.running());
                continue;
            }
            String real = now.get(n.kind() + n.scrambled() + (n.kind() == 'm' ? n.descriptor() : ""));
            if (real == null || real.isEmpty() || n.descriptor() == null || n.descriptor().isEmpty()) continue;
            String readable = TYPE.matcher(n.descriptor()).replaceAll(m -> Matcher.quoteReplacement("L" + classes.getOrDefault(m.group(1), m.group(1)) + ";"));
            to.add("\t" + n.kind() + "\t" + readable + "\t" + real + "\t" + n.running());
        }
        return to;
    }

    private static final String FIRST_USE = "antimatter/first-use.txt";

    /** The classes a start needs first, under the names of the loader's game. Every line says how many letters it has in common with the one before, and then the rest. */
    private static String firstUse(List<String> lines, Map<String, String> known) {
        StringBuilder out = new StringBuilder();
        String read = "", last = "";
        for (String l : lines) {
            int space = l.indexOf(' ');
            if (space < 1) continue;
            read = read.substring(0, Integer.parseInt(l.substring(0, space))) + l.substring(space + 1);
            // as they are in the jar: java.package.Outer$Inner
            String name = known.getOrDefault(read.replace('.', '/'), read).replace('/', '.');
            int same = 0;
            while (same < last.length() && same < name.length() && last.charAt(same) == name.charAt(same)) same++;
            out.append(same).append(' ').append(name.substring(same)).append('\n');
            last = name;
        }
        return out.toString();
    }

    // ---- small things

    private static String ours(String name) {
        return BASE + "plain/game/" + name.substring(name.lastIndexOf('/') + 1);
    }

    private static String stem(String name) {
        return name.substring(0, name.lastIndexOf('.'));
    }

    private static List<String> words(String text) {
        return Stream.of(text.trim().split("\\s+")).filter(w -> !w.isEmpty()).toList();
    }

    private static List<String> text(List<Path> paths) {
        return paths.stream().map(Path::toString).toList();
    }

    /** The files directly in a folder. */
    private static List<Path> list(Path folder, String end) {
        return Tools.files(folder, end).stream().filter(f -> f.getParent().equals(folder)).toList();
    }

    private static List<Path> with(Path first, List<Path> rest) {
        return all(List.of(first), rest);
    }

    @SafeVarargs
    private static List<Path> all(List<Path>... lists) {
        return Stream.of(lists).flatMap(List::stream).toList();
    }

    /** Names and values in turn, in this order. */
    static Map<String, Object> map(Object... all) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < all.length; i += 2) m.put(all[i].toString(), all[i + 1]);
        return m;
    }
}
