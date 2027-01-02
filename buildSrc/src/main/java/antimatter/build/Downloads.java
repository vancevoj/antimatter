package antimatter.build;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** Fetches what a build needs, once: Minecraft from Mojang, the mod loader and the build tools from their public servers. */
final class Downloads {
    static final String CENTRAL = "https://repo1.maven.org/maven2", FABRIC = "https://maven.fabricmc.net", FORGE = "https://maven.minecraftforge.net",
            NEOFORGE = "https://maven.neoforged.net/releases", TERRAFORMERS = "https://maven.terraformersmc.com/releases";
    private static final String MANIFEST = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json", ASM = "9.10.1";
    private final HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(30)).build();
    private final Path root;
    private final Tools tools;
    private final Consumer<String> say;

    Downloads(Path root, Tools tools, Consumer<String> say) {
        this.root = Tools.make(root);
        this.tools = tools;
        this.say = say;
    }

    /** @param sha1 what the file has to be, or null */
    Path get(String url, String path, String sha1) {
        Path file = root.resolve(path);
        if (Files.exists(file)) return file;
        say.accept("fetching " + url.substring(url.lastIndexOf('/') + 1));
        try {
            HttpResponse<byte[]> r = http.send(HttpRequest.newBuilder(URI.create(url)).header("User-Agent", "antimatter-build").timeout(Duration.ofMinutes(5)).build(), HttpResponse.BodyHandlers.ofByteArray());
            if (r.statusCode() != 200) throw new IllegalStateException(url + " answers " + r.statusCode());
            if (sha1 != null && !HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(r.body())).equals(sha1)) throw new IllegalStateException(url + " is damaged");
            Path part = Tools.write(file.resolveSibling(file.getFileName() + ".part"), r.body());
            return Files.move(part, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | NoSuchAlgorithmException e) {
            throw new IllegalStateException(url + " cannot be fetched", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    /** {@code group:name:version}, and perhaps {@code :classifier}. */
    Path maven(String server, String coordinates) {
        String[] c = coordinates.split(":");
        String path = c[0].replace('.', '/') + "/" + c[1] + "/" + c[2] + "/" + c[1] + "-" + c[2] + (c.length > 3 ? "-" + c[3] : "") + ".jar";
        String url = server + "/" + path;
        return get(url, url.substring(url.indexOf('/', 8) + 1), null);
    }

    /** {@code names}: Mojang's list of names, null where the names in the game are the real ones. */
    record Minecraft(Path client, Path names, List<Path> libraries) {
    }

    @SuppressWarnings("unchecked")
    Minecraft minecraft(String version) {
        Map<String, Object> v = version(version);
        if (v == null) { // newer than the list from last time
            Tools.delete(root.resolve("manifest.json"));
            v = version(version);
        }
        if (v == null) throw new IllegalStateException("Mojang has no Minecraft " + version);
        Map<String, Object> about = Json.read(get((String) v.get("url"), "minecraft/" + version + ".json", (String) v.get("sha1")));
        Map<String, Map<String, Object>> files = (Map<String, Map<String, Object>>) about.get("downloads");
        Map<String, Object> client = files.get("client"), names = files.get("client_mappings");
        List<Path> libraries = new ArrayList<>();
        for (Map<String, Object> l : (List<Map<String, Object>>) about.get("libraries")) {
            Map<String, Object> d = (Map<String, Object>) l.get("downloads"), a = d == null ? null : (Map<String, Object>) d.get("artifact");
            if (a != null && !((String) a.get("path")).contains("natives-") && !((String) a.get("path")).contains("-osx-")) libraries.add(get((String) a.get("url"), "libraries/" + a.get("path"), (String) a.get("sha1")));
        }
        return new Minecraft(get((String) client.get("url"), "minecraft/" + version + ".jar", (String) client.get("sha1")),
                names == null ? null : get((String) names.get("url"), "minecraft/" + version + "-names.txt", (String) names.get("sha1")), libraries);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> version(String version) {
        for (Map<String, Object> v : (List<Map<String, Object>>) Json.read(get(MANIFEST, "manifest.json", null)).get("versions")) if (version.equals(v.get("id"))) return v;
        return null;
    }

    List<Path> asm() {
        List<Path> all = new ArrayList<>();
        for (String n : List.of("asm", "asm-tree", "asm-commons", "asm-util", "asm-analysis")) all.add(maven(CENTRAL, "org.ow2.asm:" + n + ":" + ASM));
        return all;
    }

    List<Path> remapper() {
        List<Path> all = new ArrayList<>(List.of(maven(FABRIC, "net.fabricmc:tiny-remapper:0.15.0"), maven(FABRIC, "net.fabricmc:mapping-io:0.9.2")));
        all.addAll(asm());
        return all;
    }

    /** Runs NeoForge's own installer into a folder of ours: it makes the game as NeoForge changes it. */
    Path neoforge(String version) {
        Path home = root.resolve("neoforge-" + version), done = home.resolve("done");
        if (Files.exists(done)) return home;
        Tools.write(home.resolve("launcher_profiles.json"), "{\"profiles\":{}}");
        Path installer = maven(NEOFORGE, "net.neoforged:neoforge:" + version + ":installer");
        say.accept("running the installer of NeoForge " + version);
        tools.run(home, "java", List.of("-jar", installer.toString(), "--installClient", home.toString()));
        Tools.write(home.resolve("version.json"), Jar.read(installer, "version.json"));
        Tools.write(done, "");
        return home;
    }
}
