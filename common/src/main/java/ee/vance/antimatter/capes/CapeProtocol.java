package ee.vance.antimatter.capes;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;
import javax.net.ssl.HttpsURLConnection;

/** The only network destinations here are fixed. Never pass a game token to this class. */
final class CapeProtocol {
    private static final String SITE = "https://vancevoj.com";
    // v3 lookups return the classic 16x16 grid, a 32x32 grid (4096 bytes), or that grid and an inside of its own (6656 bytes).
    private static final String DESIGNS = SITE + "/api/capes/v3/designs/";
    private static final String STARS = SITE + "/api/star/v1";
    private static final HexFormat HEX = HexFormat.of();

    private static String digest(String value) {
        try {
            return HEX.formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    static String designKey(UUID id) {
        return digest("antimatter-cape-v1:" + id.toString().replace("-", ""));
    }

    /** Another key than the one of the cape, and only the first part: who sees one of them learns nothing about the other. */
    static String starKey(UUID id) {
        return digest("antimatter-star-v1:" + id.toString().replace("-", "")).substring(0, 16);
    }

    /** Says that {@code me} (or nobody: null) has Antimatter, and asks which of these players have it: their places in the list. */
    static int[] stars(UUID me, java.util.List<UUID> ask) throws IOException {
        return stars(me, ask, body -> request(URI.create(STARS), body, null));
    }

    @FunctionalInterface interface Post {
        byte[] send(String body) throws IOException;
    }

    static int[] stars(UUID me, java.util.List<UUID> ask, Post post) throws IOException {
        var body = new StringBuilder("{");
        if (me != null) body.append("\"me\":\"").append(starKey(me)).append("\",");
        body.append("\"ask\":[");
        for (int i = 0; i < ask.size(); i++) body.append(i == 0 ? "\"" : ",\"").append(starKey(ask.get(i))).append('"');
        byte[] got = post.send(body.append("]}").toString());
        try {
            var list = JsonParser.parseString(new String(got, StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonArray("stars");
            int[] out = new int[list.size()];
            for (int i = 0; i < out.length; i++) out[i] = list.get(i).getAsInt();
            return out;
        } catch (RuntimeException e) {
            throw new IOException("Invalid answer");
        }
    }

    static void noStar(UUID me) throws IOException {
        request(URI.create(STARS), "{\"off\":\"" + starKey(me) + "\"}", null);
    }

    /** Null means the account has no published cape. Other errors are transient. */
    static byte[] design(UUID id) throws IOException {
        byte[] data = request(URI.create(DESIGNS + designKey(id)), null, null);
        if (data != null && !CapePixels.valid(data)) throw new IOException("Invalid design");
        return data;
    }

    private static byte[] request(URI uri, String body, String claim) throws IOException {
        var connection = (HttpsURLConnection) uri.toURL().openConnection();
        if (claim != null) connection.setRequestProperty("X-Antimatter-Cape-Claim", claim);
        connection.setInstanceFollowRedirects(false);
        connection.setUseCaches(false);
        connection.setConnectTimeout(5000);
        connection.setReadTimeout(6000);
        String type = body == null ? "application/octet-stream" : "application/json";
        connection.setRequestProperty("Accept", type);
        connection.setRequestProperty("User-Agent", "Antimatter-Capes/1");
        try {
            if (body != null) {
                byte[] payload = body.getBytes(StandardCharsets.US_ASCII);
                connection.setRequestMethod("POST");
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", type);
                connection.setFixedLengthStreamingMode(payload.length);
                try (var out = connection.getOutputStream()) { out.write(payload); }
            }
            int status = connection.getResponseCode();
            if (status == 404 && body == null) return null;
            String mime = connection.getContentType();
            if (status != 200 || mime == null || !type.equalsIgnoreCase(mime.split(";", 2)[0].trim())) {
                throw new IOException("Cape service unavailable");
            }
            try (var in = connection.getInputStream()) {
                byte[] data = in.readNBytes(CapePixels.MOST + 1);
                if (data.length > CapePixels.MOST) throw new IOException("Oversized response");
                return data;
            }
        } finally {
            connection.disconnect();
        }
    }
}
