package antimatter.build;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** What a mod loader needs from the build. */
interface Loader {
    /** A name of the game: its kind (c, f or m), the scrambled name and descriptor, and what the loader's game calls it. */
    record Name(char kind, String scrambled, String descriptor, String running) {
    }

    /** What the code is compiled against. */
    List<Path> jars();

    /** The names the loader's game has where they are not Mojang's own. */
    default List<Name> names() {
        return List.of();
    }

    /** The game as the loader changes it, or null: it does not. */
    default Path game(Path to) {
        return null;
    }

    /** The description of the mod. */
    void describe(Jar jar);

    final class Fabric implements Loader {
        private final Map<String, Object> edition;
        private final Downloads downloads;
        private final String minecraft;

        Fabric(Map<String, Object> edition, Downloads downloads) {
            this.edition = edition;
            this.downloads = downloads;
            minecraft = (String) edition.get("minecraft");
        }

        /** Beside the loader modules of Fabric API and Mod Menu whose public interfaces the code names. They are never needed to run. */
        @Override
        @SuppressWarnings("unchecked")
        public List<Path> jars() {
            List<Path> all = new ArrayList<>(List.of(downloads.maven(Downloads.FABRIC, "net.fabricmc:fabric-loader:" + edition.get("fabricLoader"))));
            for (String m : (List<String>) edition.getOrDefault("fabricApi", List.of())) all.add(downloads.maven(Downloads.FABRIC, "net.fabricmc.fabric-api:" + m));
            if (edition.get("modmenu") != null) all.add(downloads.maven(Downloads.TERRAFORMERS, "com.terraformersmc:modmenu:" + edition.get("modmenu")));
            return all;
        }

        @Override
        public List<Name> names() {
            List<Name> all = new ArrayList<>();
            String[] lines = new String(Jar.read(downloads.maven(Downloads.FABRIC, "net.fabricmc:intermediary:" + minecraft + ":v2"), "mappings/mappings.tiny"), java.nio.charset.StandardCharsets.UTF_8).split("\n", -1);
            for (int i = 1; i < lines.length; i++) {
                String[] p = lines[i].split("\t", -1);
                if (p[0].equals("c")) all.add(new Name('c', p[1], null, p[2]));
                else if (p.length > 4 && (p[1].equals("m") || p[1].equals("f"))) all.add(new Name(p[1].charAt(0), p[3], p[2], p[4]));
            }
            return all;
        }

        @Override
        public void describe(Jar jar) {
            boolean real = minecraft.startsWith("26."); // the game has Mojang's names itself
            // For the workshops of mod developers: Fabric's build tool reads from this which names the jar has, and that the patches name their targets themselves.
            jar.put("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\nImplementation-Title: Antimatter\nImplementation-Version: " + edition.get("version") + "\nFabric-Jar-Type: classes\nFabric-Mapping-Namespace: "
                    + (real ? "official" : "intermediary") + "\nFabric-Minecraft-Version: " + minecraft + "\n" + (real ? "" : "Fabric-Loom-Mixin-Remap-Type: static\n") + "\n");
            Map<String, Object> starts = Edition.map("preLaunch", List.of("rip.antimatter.fabric.PreLaunch"));
            if (edition.get("modmenu") != null) starts.put("modmenu", List.of("rip.antimatter.fabric.ModMenuEntry"));
            jar.put("fabric.mod.json", Json.write(Edition.map("schemaVersion", 1, "id", "antimatter", "version", edition.get("version"), "name", "Antimatter",
                    "description", "Makes Minecraft faster: more frames, quicker loading, less memory.", "authors", List.of("vancevoj"), "license", "LicenseRef-PolyForm-Shield-1.0.0",
                    "contact", Edition.map("homepage", "https://vancevoj.com", "issues", "https://github.com/vancevoj/antimatter/issues"), "icon", "antimatter-icon-128.png", "environment", "client",
                    "entrypoints", starts, "mixins", List.of("antimatter-rules.mixins.json", "antimatter-plain.mixins.json", "antimatter.mixins.json"),
                    "depends", Edition.map("fabricloader", ">=" + edition.getOrDefault("fabricLoaderFrom", "0.16.10"), "minecraft", edition.getOrDefault("worksOn", minecraft), "java", ">=" + edition.get("java")), "breaks", Edition.map("antimatter_shaders", "<" + edition.get("shadersLeast")))));
        }
    }

    /** From 26.x on the game has Mojang's names, and NeoForge's own installer makes it as NeoForge changes it. */
    final class NeoForge implements Loader {
        /** The build has its own. */
        private static final List<String> SKIP = List.of("asm", "asm-tree", "asm-commons", "asm-util", "asm-analysis");
        private final Map<String, Object> edition;
        private final Path home, universal;
        private final String version;

        NeoForge(Map<String, Object> edition, Downloads downloads) {
            this.edition = edition;
            version = (String) edition.get("neoforge");
            home = downloads.neoforge(version);
            universal = home.resolve("libraries/net/neoforged/neoforge/" + version + "/neoforge-" + version + "-universal.jar");
        }

        /** The Minecraft versions the finished jar runs on, as NeoForge writes them. */
        private static String worksOn(Map<String, Object> edition) {
            return edition.get("worksOn") instanceof List<?> all ? String.join(",", all.stream().map(String::valueOf).toList()) : edition.get("minecraft").toString();
        }

        @Override
        @SuppressWarnings("unchecked")
        public List<Path> jars() {
            List<Path> all = new ArrayList<>();
            for (Map<String, Object> l : (List<Map<String, Object>>) Json.read(home.resolve("version.json")).get("libraries")) {
                Path p = home.resolve("libraries").resolve((String) ((Map<String, Map<String, Object>>) l.get("downloads")).get("artifact").get("path"));
                if (!SKIP.contains(p.getParent().getParent().getFileName().toString())) all.add(p);
            }
            // The patch helpers NeoForge carries inside.
            Path extras = home.resolve("mixinextras.jar");
            if (!java.nio.file.Files.exists(extras)) Tools.write(extras, Jar.read(universal, Jar.names(universal).stream().filter(n -> n.contains("/mixinextras-")).findFirst().orElseThrow()));
            all.add(extras);
            return all;
        }

        /** With NeoForge itself in the same jar. */
        @Override
        public Path game(Path to) {
            try (Jar jar = new Jar(to)) {
                for (Path p : List.of(home.resolve("libraries/net/neoforged/minecraft-client-patched/" + version + "/minecraft-client-patched-" + version + ".jar"), universal)) Jar.each(p, n -> n.endsWith(".class"), jar::put);
            }
            return to;
        }

        @Override
        public void describe(Jar jar) {
            jar.put("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\nImplementation-Title: Antimatter\nImplementation-Version: " + edition.get("version") + "\n\n");
            jar.put("META-INF/neoforge.mods.toml", """
                    modLoader = "javafml"
                    loaderVersion = "[1,)"
                    license = "LicenseRef-PolyForm-Shield-1.0.0"
                    issueTrackerURL = "https://github.com/vancevoj/antimatter/issues"

                    [[mods]]
                    modId = "antimatter"
                    version = "@VERSION@"
                    displayName = "Antimatter"
                    displayURL = "https://vancevoj.com"
                    iconFile = "antimatter-icon-128.png"
                    authors = "vancevoj"
                    description = '''
                    The fastest your game will ever be. Make Minecraft buttery smooth with higher FPS and faster loading times.

                    Antimatter finds out faster what is in view, leaves out land behind land, reads and draws mobs on several cores, builds chunks quicker and speeds up lighting, chunk loading and game ticks. When it is the only mod, it is faster still.

                    On the first start it picks render distance, graphics and other settings for your PC. All of it can be changed in the video settings.
                    '''

                    [[mixins]]
                    config = "antimatter-rules.mixins.json"
                    [[mixins]]
                    config = "antimatter-plain.mixins.json"
                    [[mixins]]
                    config = "antimatter.mixins.json"

                    [[dependencies.antimatter]]
                    modId = "neoforge"
                    type = "required"
                    versionRange = "[@FROM@,)"
                    ordering = "NONE"
                    side = "CLIENT"

                    [[dependencies.antimatter]]
                    modId = "minecraft"
                    type = "required"
                    versionRange = "[@MINECRAFT@]"
                    ordering = "NONE"
                    side = "CLIENT"

                    [[dependencies.antimatter]]
                    modId = "antimatter_shaders"
                    type = "incompatible"
                    reason = "Antimatter Shaders is too old for this Antimatter. Get its newest version on vancevoj.com."
                    versionRange = "(,@SHADERS@)"
                    ordering = "NONE"
                    side = "CLIENT"
                    """.replace("@VERSION@", edition.get("version").toString()).replace("@FROM@", edition.get("neoforgeFrom").toString()).replace("@SHADERS@", edition.get("shadersLeast").toString()).replace("@MINECRAFT@", worksOn(edition)));
        }

        /**
         * NeoForge opens its first window before it knows any mod, and only asks jars that are not mods themselves. So the finished jar is the part that makes the window, and
         * carries the mod inside.
         *
         * @param early the classes of that window
         * @param start the classes of the mod, of which the packages start and early are needed here too
         */
        void wrap(Jar jar, byte[] mod, Path modJar, Path early, Path start, Path resources) {
            String version = edition.get("version").toString();
            jar.put("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\nImplementation-Title: Antimatter\nImplementation-Version: " + version + "\nFMLModType: LIBRARY\nAutomatic-Module-Name: antimatter.start\n\n");
            jar.put("META-INF/services/net.neoforged.neoforgespi.earlywindow.GraphicsBootstrapper", "rip.antimatter.neo.early.EarlyChoice\n");
            jar.put("META-INF/services/net.neoforged.neoforgespi.earlywindow.ImmediateWindowProvider", "rip.antimatter.neo.early.EarlyWindow\n");
            jar.put("META-INF/jarjar/metadata.json", Json.write(Edition.map("jars", List.of(Edition.map("identifier", Edition.map("group", "rip.antimatter", "artifact", "antimatter"),
                    "version", Edition.map("range", "[" + version + ",)", "artifactVersion", version), "path", "META-INF/jarjar/antimatter-mod.jar")))));
            for (Path f : Tools.files(early, ".class")) jar.put(Tools.name(early, f), Tools.bytes(f));
            // early: the menus behind the buttons of the title
            for (String p : List.of("early", "start")) {
                Path folder = start.resolve(Edition.BASE + p);
                for (Path f : Tools.files(folder, n -> n.endsWith(".class") && !n.startsWith("StartHand"))) if (f.getParent().equals(folder)) jar.put(Tools.name(start, f), Tools.bytes(f));
            }
            Path pictures = resources.resolve("antimatter-start");
            for (Path f : Tools.files(pictures)) if (f.getParent().equals(pictures)) jar.put("antimatter-start/" + f.getFileName(), Tools.bytes(f));
            byte[] video = Jar.read(modJar, "antimatter-video.tsv");
            if (video != null) jar.put("antimatter-video.tsv", video);
            jar.put("META-INF/jarjar/antimatter-mod.jar", mod);
        }
    }
}
