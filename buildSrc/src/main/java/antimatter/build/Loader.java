package antimatter.build;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The class path and game names for a mod loader. */
interface Loader {
    record Name(char kind, String scrambled, String descriptor, String running) {}

    List<Path> jars();

    List<Name> names();

    final class Fabric implements Loader {
        private final Map<String, Object> edition;
        private final Downloads downloads;

        Fabric(Map<String, Object> edition, Downloads downloads) {
            this.edition = edition;
            this.downloads = downloads;
        }

        @Override
        public List<Path> jars() {
            return List.of(downloads.maven(Downloads.FABRIC, "net.fabricmc:fabric-loader:" + edition.get("fabricLoader")));
        }

        @Override
        public List<Name> names() {
            List<Name> all = new ArrayList<>();
            Path names = downloads.maven(Downloads.FABRIC, "net.fabricmc:intermediary:" + edition.get("minecraft") + ":v2");
            for (String line : new String(Jar.read(names, "mappings/mappings.tiny"), StandardCharsets.UTF_8).lines().toList()) {
                String[] p = line.split("\t", -1);
                if (p[0].equals("c")) all.add(new Name('c', p[1], null, p[2]));
                else if (p.length > 4 && (p[1].equals("m") || p[1].equals("f"))) all.add(new Name(p[1].charAt(0), p[3], p[2], p[4]));
            }
            return all;
        }
    }

    final class Forge implements Loader {
        private static final List<String> LIBRARIES = List.of("fmlcore", "fmlloader", "eventbus", "forgespi", "mergetool", "securejarhandler", "modlauncher", "maven-artifact");
        private final Path home, libraries;
        private final String forge, mcp;
        private final Map<String, String> fields = new HashMap<>();

        Forge(Map<String, Object> edition, Downloads downloads, String descriptors) {
            forge = edition.get("forge").toString();
            mcp = edition.get("minecraft") + "-" + edition.get("mcp");
            home = downloads.forge(forge);
            libraries = home.resolve("libraries");
            // The merged Forge table omits field types. Get them from the original client.
            descriptors.lines().forEach(line -> {
                int end = line.lastIndexOf(' ');
                if (end > 0) fields.put(line.substring(0, end), line.substring(end + 1));
            });
        }

        @Override
        @SuppressWarnings("unchecked")
        public List<Path> jars() {
            List<Path> all = new ArrayList<>();
            all.add(libraries.resolve("net/minecraftforge/javafmllanguage/" + forge + "/javafmllanguage-" + forge + ".jar"));
            for (Map<String, Object> item : (List<Map<String, Object>>) Json.read(home.resolve("version.json")).get("libraries")) {
                Map<String, Map<String, String>> files = (Map<String, Map<String, String>>) item.get("downloads");
                Path file = libraries.resolve(files.get("artifact").get("path"));
                if (LIBRARIES.contains(file.getParent().getParent().getFileName().toString())) all.add(file);
            }
            return all;
        }

        @Override
        public List<Name> names() {
            Path table = libraries.resolve("de/oceanlabs/mcp/mcp_config/" + mcp + "/mcp_config-" + mcp + "-mappings-merged.txt");
            List<Name> all = new ArrayList<>();
            String owner = null;
            for (String line : Tools.lines(table)) {
                if (line.isBlank() || line.startsWith("tsrg2 ") || line.startsWith("\t\t")) continue;
                String[] p = line.trim().split(" ");
                if (!line.startsWith("\t")) {
                    owner = p[0];
                    all.add(new Name('c', owner, null, p[1]));
                } else if (p.length == 2) all.add(new Name('f', p[0], fields.get(owner + " " + p[0]), p[1]));
                else all.add(new Name('m', p[0], p[1], p[2]));
            }
            return all;
        }

        /** The changed classes take precedence over their original versions. */
        Path game(Path to) {
            String base = "net/minecraftforge/forge/" + forge + "/forge-" + forge;
            try (Jar jar = new Jar(to)) {
                for (String part : List.of(base + "-client.jar", "net/minecraft/client/" + mcp + "/client-" + mcp + "-srg.jar", base + "-universal.jar"))
                    Jar.each(libraries.resolve(part), n -> n.endsWith(".class"), jar::put);
            }
            return to;
        }
    }
}
