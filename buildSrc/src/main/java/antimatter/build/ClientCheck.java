package antimatter.build;

import groovy.json.JsonSlurper;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.jar.JarFile;

/** Checks the actual jar that a player would install. */
public final class ClientCheck {
    private ClientCheck() {}

    public static void verify(Path file, Path definition) {
        Map<String, Object> about = Json.read(definition);
        String target = about.get("minecraft").toString();
        String loader = about.get("loader").toString();
        String version = about.get("version").toString();
        int limit = 44 + Integer.parseInt(about.get("java").toString());
        try (JarFile jar = new JarFile(file.toFile())) {
            var names = new HashSet<String>();
            int classes = 0;
            for (var entries = jar.entries(); entries.hasMoreElements();) {
                var entry = entries.nextElement();
                String name = entry.getName();
                require(names.add(name), "Duplicate entry " + name);
                require(!name.startsWith("com/seibel/distanthorizons/") && !name.startsWith("net/minecraft/server/"), "Unexpected dependency " + name);
                if (name.startsWith("rip/antimatter/") && name.endsWith(".class")) {
                    try (var in = jar.getInputStream(entry)) {
                        byte[] header = in.readNBytes(8);
                        require(header.length == 8 && header[6] == 0 && (header[7] & 255) <= limit, "Check the Java version of " + name);
                    }
                    classes++;
                }
                if (name.startsWith("antimatter") && name.endsWith(".mixins.json")) {
                    Map<?, ?> config = (Map<?, ?>) json(jar, name);
                    require(!config.containsKey("server") && !config.containsKey("mixins"), "Non-client patches in " + name);
                    require(config.get("client") instanceof List<?> list && !list.isEmpty(), "Missing client patches in " + name);
                    for (Object patch : (List<?>) config.get("client")) {
                        String type = config.get("package") + "." + patch;
                        require(jar.getEntry(type.replace('.', '/') + ".class") != null, "Patch class missing for " + type);
                    }
                }
            }
            require(classes > 0, "Missing Antimatter classes");
            require(names.contains("META-INF/MANIFEST.MF"), "Missing manifest");
            require(names.contains("antimatter.mixins.json"), "Missing patch list");
            require(names.contains("antimatter-plain.mixins.json"), "Missing platform patch list");
            require(loader.equals("none") || names.contains("antimatter-rules.mixins.json"), "Missing loader patch list");
            switch (loader) {
                case "none" -> {
                    String main = jar.getManifest().getMainAttributes().getValue("Main-Class");
                    require(main != null && jar.getEntry(main.replace('.', '/') + ".class") != null, "Missing installer");
                    Properties data = new Properties();
                    try (InputStream in = open(jar, "antimatter-install.properties")) {
                        data.load(in);
                    }
                    require(target.equals(data.getProperty("minecraft")) && version.equals(data.getProperty("version")), "Installer version mismatch");
                }
                case "fabric" -> {
                    Map<?, ?> data = (Map<?, ?>) json(jar, "fabric.mod.json");
                    require("client".equals(data.get("environment")) && version.equals(data.get("version"))
                            && target.equals(((Map<?, ?>) data.get("depends")).get("minecraft")), "Fabric client metadata mismatch");
                }
                case "forge" -> {
                    try (InputStream in = open(jar, "META-INF/mods.toml")) {
                        String data = new String(in.readAllBytes(), StandardCharsets.UTF_8).replaceAll("\\s+", "");
                        var sides = java.util.regex.Pattern.compile("side=\"([^\"]+)\"").matcher(data).results().toList();
                        require(!sides.isEmpty() && sides.stream().allMatch(side -> side.group(1).equals("CLIENT"))
                                && data.contains("version=\"" + version + "\"") && data.contains("versionRange=\"[" + target + "]\""), "Forge client metadata mismatch");
                    }
                }
                default -> throw new IllegalStateException("Unknown loader " + loader);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static InputStream open(JarFile jar, String name) throws IOException {
        var entry = jar.getEntry(name);
        require(entry != null, "Missing " + name);
        return jar.getInputStream(entry);
    }

    private static Object json(JarFile jar, String name) throws IOException {
        try (InputStream in = open(jar, name)) {
            return new JsonSlurper().parse(in, "UTF-8");
        }
    }

    private static void require(boolean okay, String message) {
        if (!okay) throw new IllegalStateException(message);
    }
}
