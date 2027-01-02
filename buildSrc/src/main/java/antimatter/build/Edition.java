package antimatter.build;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/** Compiles the Java 8 client and translates its references into the selected game's names. */
public final class Edition {
    private static final String BASE = "rip/antimatter/";
    private static final String INSTALL = "rip.antimatter.install.";
    private static final String LIBS = "https://libraries.minecraft.net";
    private static final Set<String> FORGE_SUPPORT = Set.of("Jars", "PatchService", "Redirect", "Rules", "Swaps");
    private final Path root, out, resources;
    private final Tools tools, java8;
    private final Downloads downloads;
    private final Map<String, Object> about;
    private final boolean forge;
    private final Consumer<String> say;
    private final List<Path> remap;

    private Edition(Path root, Path cache, Path jdk, Path runtime, Consumer<String> say) {
        this.root = root;
        out = Tools.make(root.resolve("build"));
        resources = root.resolve("src/main/resources");
        tools = new Tools(jdk, runtime);
        java8 = new Tools(runtime);
        this.say = say;
        downloads = new Downloads(cache, tools, say);
        about = Json.read(root.resolve("edition.json"));
        forge = switch (about.get("loader").toString()) {
            case "forge" -> true;
            case "none" -> false;
            default -> throw new IllegalArgumentException("Unknown edition " + about.get("loader"));
        };
        List<Path> cp = downloads.remapper();
        Path compiled = tools.javac(out.resolve("tools"), cp, Tools.files(root.resolve("tools"), ".java"), "21");
        remap = new ArrayList<>(List.of(compiled));
        remap.addAll(cp);
    }

    public static Path build(Path root, Path downloads, Path jdk, Path runtime, Consumer<String> say) {
        return new Edition(root, downloads, jdk, runtime, say).build();
    }

    @SuppressWarnings("unchecked")
    private Path build() {
        String version = about.get("minecraft").toString();
        Downloads.Minecraft game = downloads.minecraft(version);
        List<Path> libraries = game.libraries().stream().filter(p -> !p.getFileName().toString().contains("20140822")
                && !p.getFileName().toString().contains("objc")).toList();
        List<Path> patches = new ArrayList<>(downloads.asm());
        Path mixin = downloads.maven(Downloads.FABRIC, "net.fabricmc:sponge-mixin:" + about.get("mixin"));
        Path extras = downloads.maven(Downloads.CENTRAL, "io.github.llamalad7:mixinextras-common:" + about.get("mixinextras"));
        Path bundledMixin = out.resolve(mixin.getFileName());
        tools.java(remap, "MixinPatch", mixin, bundledMixin);
        patches.add(bundledMixin);
        patches.add(extras);

        Path mcp = Tools.make(out.resolve("mcp"));
        Names names = new Names((List<String>) about.get("names"), downloads, mcp, tools.java(remap, "Fields", game.client()));
        Path tiny = names.write(out.resolve("names.tiny"));
        Path raw = game.client();
        List<Path> loader = new ArrayList<>();
        Path universal = null;
        if (forge) {
            String id = about.get("forge").toString();
            String file = "forge-" + id + "-universal.jar";
            universal = downloads.get(Downloads.FORGE + "/net/minecraftforge/forge/" + id + "/" + file, "forge-" + version + "/" + file, null);
            Path lzma = downloads.maven(LIBS, "lzma:lzma:0.0.1");
            loader.add(downloads.maven(LIBS, "net.minecraft:launchwrapper:1.12"));
            loader.add(lzma);
            loader.add(downloads.maven(LIBS, "java3d:vecmath:1.5.2"));
            loader.add(downloads.maven(LIBS, "net.sf.trove4j:trove4j:3.0.3"));
            Path utility = tools.javac(out.resolve("forge-tools"), List.of(universal, lzma),
                    Tools.files(root.resolve("forge-tools"), ".java"), "8");
            // Only the older runtime has the Pack200 reader used by this Forge version.
            raw = out.resolve("game-forge.jar");
            java8.java(List.of(utility, universal, lzma), "ForgeGame", universal, game.client(), raw);
        }
        Path named = out.resolve("named.jar");
        tools.java(remap, "Named", tiny, mcp, raw, named);

        Path main = root.resolve("src/main/java");
        List<Path> support = new ArrayList<>(Tools.files(root.resolve("src/installer/java"), ".java"));
        for (String c : List.of("Feature", "Config", "Guard", "Log", "Patches"))
            support.add(main.resolve(BASE + "core/" + c + ".java"));
        Path player = tools.javac(out.resolve("player"), all(patches, libraries), support, "8");
        Path opened = out.resolve("open.jar");
        Path access = root.resolve("rules.txt");
        Path devRules = Tools.write(out.resolve("rules-mcp.txt"), names.rules(access, Names.Target.MCP));
        tools.java(all(List.of(player), downloads.asm()), INSTALL + "Rules", devRules, named, opened);

        List<Path> compile = new ArrayList<>(List.of(opened));
        if (forge) {
            Path gameJar = raw;
            compile.add(translate(tiny, universal, "forge-mcp.jar", "obf", "mcp", all(List.of(gameJar), libraries, loader)));
            compile.addAll(loader);
        }
        compile.addAll(libraries);
        compile.addAll(patches);
        compile.add(player);
        Path classes = tools.javac(out.resolve("classes"), compile, Tools.files(main, ".java"), "8");
        Path own = out.resolve("ours-mcp.jar");
        Path config = resources.resolve("antimatter.mixins.json");
        if (Json.read(config).containsKey("server") || !Json.read(config).containsKey("client"))
            throw new IllegalStateException("Client patches required");
        try (Jar jar = new Jar(own)) {
            jar.put("antimatter.mixins.json", Tools.bytes(config));
            jar.folder(classes);
        }
        String target = forge ? "srg" : "obf";
        Path running = translate(tiny, own, "ours-" + target + ".jar", "mcp", target, compile);
        Names.Target namespace = forge ? Names.Target.FORGE : Names.Target.CLIENT;
        Path result = out.resolve(about.get("jar").toString());
        Path bundled = forge ? out.resolve("bundled.jar") : result;
        try (Jar jar = new Jar(bundled)) {
            if (!forge) jar.put("META-INF/MANIFEST.MF", Tools.bytes(root.resolve("manifest.txt")));
            jar.folder(resources);
            jar.put("antimatter-rules.txt", names.rules(access, namespace));
            // Only the game's classes. The loader must never ask a mod to initialize during prefetch.
            StringBuilder classesToRead = new StringBuilder();
            for (String row : new String(Tools.bytes(tiny), java.nio.charset.StandardCharsets.UTF_8).lines().toList()) {
                if (!row.startsWith("c\t")) continue;
                String[] name = row.split("\t");
                String path = name[3];
                if (path.contains("$")) continue;
                int stage = path.startsWith("net/minecraft/client/renderer/block/model/")
                        || path.startsWith("net/minecraft/client/resources/")
                        || path.startsWith("net/minecraft/client/renderer/texture/")
                        || path.startsWith("net/minecraft/block/state/") ? 0
                        : path.startsWith("net/minecraft/network/play/") || path.startsWith("net/minecraft/client/particle/")
                        || path.startsWith("net/minecraft/client/renderer/entity/") || path.startsWith("net/minecraft/world/chunk/") ? 1 : -1;
                if (stage >= 0) classesToRead.append(stage).append(name[1].replace('/', '.')).append('\n');
            }
            jar.put("antimatter-prefetch.txt", classesToRead.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            jar.put("antimatter-swaps.txt", names.swaps(root.resolve("swaps.txt"), namespace));
            Jar.each(running, n -> n.endsWith(".class"), jar::put);
            jar.folder(player);
            for (Path library : patches) include(library, jar);
        }
        if (forge) relocate(bundled, result);
        verify(result);
        Map<String, Object> api = new LinkedHashMap<>(about);
        api.put("compile", all(List.of(classes), compile).stream().map(Path::toString).toList());
        Tools.write(out.resolve("addon.json"), Json.write(api));
        say.accept("Built " + result.getFileName());
        return result;
    }

    private Path translate(Path names, Path source, String name, String from, String to, List<Path> cp) {
        Path output = out.resolve(name);
        Tools.delete(output);
        tools.java(remap, "Remap", names, from, to, source, output, cp);
        return output;
    }

    private static void include(Path library, Jar jar) {
        String label = library.getFileName().toString().replaceFirst("\\.jar$", "");
        Jar.each(library, n -> true, (name, bytes) -> {
            String lower = name.toLowerCase(Locale.ROOT);
            if (lower.endsWith("module-info.class") || lower.endsWith("manifest.mf") || lower.startsWith("meta-inf/versions/")
                    || lower.startsWith("meta-inf/maven/") || lower.startsWith("meta-inf/services/")
                    || name.startsWith("org/spongepowered/tools/")) return;
            if (name.startsWith("org/spongepowered/asm/launch/") && Set.of("ContainerHandleModLauncherEx",
                    "MixinLaunchPlugin", "MixinTransformationService").contains(simple(name))) return;
            if (lower.contains("license") || lower.contains("notice")) {
                jar.put("META-INF/licenses/" + label + "-" + Path.of(name).getFileName(), bytes);
            } else if (name.endsWith(".class") || name.endsWith(".json")) jar.put(name, bytes);
        });
    }

    private static String simple(String entry) {
        return entry.substring(entry.lastIndexOf('/') + 1).split("[.$]", 2)[0];
    }

    private void relocate(Path bundled, Path result) {
        String prefix = BASE + "lib/";
        Path moved = out.resolve("moved.jar");
        tools.java(remap, "Relocate", bundled, moved, "org/spongepowered/=" + prefix + "mixin/",
                "org/objectweb/asm/=" + prefix + "asm/", "com/llamalad7/mixinextras/=" + prefix + "extras/");
        try (Jar jar = new Jar(result)) {
            jar.put("META-INF/MANIFEST.MF", Tools.bytes(root.resolve("manifest.txt")));
            Jar.each(moved, n -> !n.startsWith(BASE + "install/") || FORGE_SUPPORT.contains(simple(n)), jar::put);
        }
    }

    private static void verify(Path result) {
        Jar.each(result, n -> n.endsWith(".class"), (n, data) -> {
            if (!(n.startsWith(BASE) || n.startsWith("org/spongepowered/") || n.startsWith("org/objectweb/asm/")
                    || n.startsWith("com/llamalad7/mixinextras/"))) throw new IllegalStateException("Unexpected class " + n);
            if (n.startsWith(BASE + "world/") || n.startsWith(BASE + "mixin/sim") || n.startsWith(BASE + "mixin/light/")
                    || n.startsWith(BASE + "mixin/bits/")) throw new IllegalStateException("Non-client patch " + n);
            if (data.length < 8 || data[6] != 0 || (data[7] & 255) > 52) throw new IllegalStateException("Not a Java 8 class " + n);
        });
    }

    @SafeVarargs
    private static List<Path> all(List<Path>... lists) {
        List<Path> result = new ArrayList<>();
        for (List<Path> list : lists) result.addAll(list);
        return result;
    }
}
