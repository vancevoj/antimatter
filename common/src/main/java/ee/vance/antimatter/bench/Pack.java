package ee.vance.antimatter.bench;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;

/**
 * The shader pack of the benchmark: Sildur's Vibrant Shaders v2.03 Medium, always the same file, taken from its author's page on
 * Modrinth when somebody starts the benchmark with shaders, and checked. It is kept in Antimatter's own folder. While the benchmark runs
 * a copy lies among the shader packs, with settings of its own, and goes away afterwards.
 */
final class Pack {
    static final String NAME = "Sildur's Vibrant Shaders v2.03 Medium", COPY = "antimatter-benchmark.zip";
    static final int SIZE = 251468;
    private static final String SHA = "49e63361afb77b3fabadbbe3215b8f94864ec320a87f96ddcba01b322e5d67bd", FILE = "Sildurs-Vibrant-Shaders-v2.03-Medium.zip";
    private static final URI SOURCE = URI.create("https://cdn.modrinth.com/data/z8EjLYqN/versions/jJN881Rl/Sildur%27s%20Vibrant%20Shaders%20v2.03%20Medium.zip");
    /** Nothing sways, so every run shows the same picture. */
    static final String OPTIONS = """
            Waving_Leaves=false
            Waving_Vines=false
            Waving_Grass=false
            Waving_Tallgrass=false
            Waving_Fire=false
            Waving_Lilypads=false
            Waving_Lanterns=false
            Waving_Entities=false
            """;

    private Pack() {
    }

    static boolean right(byte[] b) {
        try {
            return b.length == SIZE && SHA.equals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b)));
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }

    /** The checked file, from the disk or from its page. Not on the render thread. */
    static Path get(Path own) throws IOException, InterruptedException {
        Path file = own.resolve(FILE);
        if (Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) && Files.size(file) == SIZE && right(Files.readAllBytes(file))) return file;
        byte[] data;
        {
            var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).followRedirects(HttpClient.Redirect.NEVER).build();
            var answer = client.send(HttpRequest.newBuilder(SOURCE).timeout(Duration.ofSeconds(25)).header("User-Agent", "Antimatter").GET().build(), HttpResponse.BodyHandlers.ofInputStream());
            try (var in = answer.body()) {
                if (answer.statusCode() != 200) throw new IOException("status " + answer.statusCode());
                data = in.readNBytes(SIZE + 1);
            }
        }
        if (!right(data)) throw new IOException("other contents than expected");
        Files.createDirectories(own);
        Path part = own.resolve(FILE + ".part");
        Files.write(part, data);
        Files.move(part, file, StandardCopyOption.REPLACE_EXISTING);
        return file;
    }

    static void lay(Path file, Path packs) throws IOException {
        Files.createDirectories(packs);
        Files.copy(file, packs.resolve(COPY), StandardCopyOption.REPLACE_EXISTING);
        Files.writeString(packs.resolve(COPY + ".txt"), OPTIONS);
    }

    static void clear(Path packs) {
        for (String n : new String[]{COPY, COPY + ".txt"}) {
            try {
                Files.deleteIfExists(packs.resolve(n));
            } catch (IOException | RuntimeException ignored) {
                // still open somewhere: the next start tries again
            }
        }
    }
}
