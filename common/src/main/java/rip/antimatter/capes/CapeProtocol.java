package rip.antimatter.capes;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.UUID;
import javax.net.ssl.HttpsURLConnection;

/** The only network destinations here are fixed. Never pass a game token to this class. */
final class CapeProtocol {
    private static final String SITE = "https://vancevoj.com";
    private static final String API = SITE + "/api/capes/v1/";
    // v3 lookups return the classic 16x16 grid, a 32x32 grid (4096 bytes), or that grid and an inside of its own (6656 bytes).
    private static final String DESIGNS = SITE + "/api/capes/v3/designs/";
    private static final String STARS = SITE + "/api/star/v1";
    private static String hex(byte[] bytes) {
        StringBuilder s = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) s.append(Character.forDigit(b >> 4 & 15, 16)).append(Character.forDigit(b & 15, 16));
        return s.toString();
    }


    @FunctionalInterface interface Proof {
        void join(String serverId) throws Exception;
    }

    @FunctionalInterface interface Endpoint {
        byte[] call(String route, String body) throws IOException;
    }

    private static String digest(String value) {
        try {
            return hex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.US_ASCII)));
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
        StringBuilder body = new StringBuilder("{");
        if (me != null) body.append("\"me\":\"").append(starKey(me)).append("\",");
        body.append("\"ask\":[");
        for (int i = 0; i < ask.size(); i++) body.append(i == 0 ? "\"" : ",\"").append(starKey(ask.get(i))).append('"');
        byte[] got = post.send(body.append("]}").toString());
        try {
            com.google.gson.JsonArray list = new JsonParser().parse(new String(got, StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonArray("stars");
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

    static String serverId(String challenge, String nonce) {
        return digest("antimatter-capes-v1:" + challenge + ":" + nonce).substring(0, 40);
    }

    static URI editor(String name, Proof proof) throws Exception {
        return editor(name, proof, CapeProtocol::request);
    }

    static URI redeem(String name, Proof proof, String code) throws Exception {
        if (code == null) return editor(name, proof);
        if (!code.matches("[a-f0-9]{64}")) throw new IOException("Invalid cape claim");
        return editor(name, proof, (route, body) -> request(URI.create(API + route), body, "verify".equals(route) ? code : null));
    }

    static URI editor(String name, Proof proof, Endpoint endpoint) throws Exception {
        if (name == null || !name.matches("[a-zA-Z0-9_]{1,16}")) throw new IOException("Invalid profile");
        String challenge = field(endpoint.call("challenge", "{}"), "challenge");
        byte[] bytes = new byte[16];
        new SecureRandom().nextBytes(bytes);
        String nonce = hex(bytes);
        if (Thread.interrupted()) throw new InterruptedException();
        proof.join(serverId(challenge, nonce));
        if (Thread.interrupted()) throw new InterruptedException();
        String ticket = field(endpoint.call("verify",
                "{\"challenge\":\"" + challenge + "\",\"nonce\":\"" + nonce + "\",\"username\":\"" + name + "\"}"), "ticket");
        return URI.create(SITE + "/capes#ticket=" + ticket);
    }

    private static String field(byte[] body, String key) throws IOException {
        try {
            com.google.gson.JsonElement value = new JsonParser().parse(new String(body, StandardCharsets.UTF_8)).getAsJsonObject().get(key);
            if (value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()
                    && value.getAsString().matches("[a-f0-9]{64}")) return value.getAsString();
        } catch (RuntimeException ignored) {
            // A parser exception can include ticket material. Never forward or log it.
        }
        throw new IOException("Invalid cape session");
    }

    static byte[] design(UUID id) throws IOException {
        byte[] data = request(URI.create(DESIGNS + designKey(id)), null, null);
        if (data != null && !CapePixels.valid(data)) throw new IOException("Invalid design");
        return data;
    }

    private static byte[] request(String route, String body) throws IOException {
        return request(URI.create(API + route), body, null);
    }

    private static byte[] request(URI uri, String body, String claim) throws IOException {
        HttpsURLConnection connection = (HttpsURLConnection) uri.toURL().openConnection();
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
                try (java.io.OutputStream out = connection.getOutputStream()) { out.write(payload); }
            }
            int status = connection.getResponseCode();
            if (status == 404 && body == null) return null;
            String mime = connection.getContentType();
            if (status != 200 || mime == null || !type.equalsIgnoreCase(mime.split(";", 2)[0].trim())) {
                throw new IOException("Cape service unavailable");
            }
            try (java.io.InputStream in = connection.getInputStream()) {
                byte[] buffer = new byte[CapePixels.MOST + 1];
                int size = 0;
                while (size < buffer.length) {
                    int n = in.read(buffer, size, buffer.length - size);
                    if (n < 0) break;
                    size += n;
                }
                byte[] data = java.util.Arrays.copyOf(buffer, size);
                if (data.length > CapePixels.MOST) throw new IOException("Oversized response");
                return data;
            }
        } finally {
            connection.disconnect();
        }
    }
}
