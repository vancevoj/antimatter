package rip.antimatter.bench;

import java.net.URL;
import javax.net.ssl.HttpsURLConnection;
import java.io.OutputStream;
import java.util.Map;
import java.util.Collections;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** One press of a button sends one report. Nothing is sent by itself, and nothing is tried again by itself. */
public final class Upload {
    public static final String HOST = "vancevoj.com";
    private static final int MOST = 256 * 1024;

    public enum Kind { ARRIVED, REFUSED, UNREACHABLE }

    /** What came back. {@code claim}: the one-time code for a cape, or null; it stays in memory only. {@code ended}: there are no free capes any more. */
    public static final class Reply {
        private final Kind kind;
        private final String claim;
        private final boolean ended;

        public Reply(Kind kind, String claim, boolean ended) {
            this.kind = kind;
            this.claim = claim;
            this.ended = ended;
        }

        public Kind kind() { return kind; }
        public String claim() { return claim; }
        public boolean ended() { return ended; }

        @Override public boolean equals(Object value) {
            if (value == this) return true;
            if (!(value instanceof Reply)) return false;
            Reply that = (Reply) value;
            return java.util.Objects.equals(this.kind, that.kind)
                    && java.util.Objects.equals(this.claim, that.claim)
                    && this.ended == that.ended;
        }

        @Override public int hashCode() {
            return java.util.Objects.hash(this.kind, this.claim, this.ended);
        }

        static final Reply REFUSED = new Reply(Kind.REFUSED, null, false), UNREACHABLE = new Reply(Kind.UNREACHABLE, null, false);

        @Override
        public String toString() {
            return "Reply";
        }
    }

    private Upload() {
    }

    private static List<String> headers(HttpsURLConnection connection, String key) {
        for (Map.Entry<String, List<String>> e : connection.getHeaderFields().entrySet())
            if (key.equalsIgnoreCase(e.getKey())) return e.getValue();
        return Collections.emptyList();
    }

    /** A full or resting service (429 and 5xx) counts as not reached: later it may work. */
    static Reply reply(int status, List<String> receipts, List<String> claims, List<String> offers) {
        if (status == 429 || status >= 500) return Reply.UNREACHABLE;
        if (status != 204 || receipts.size() != 1 || !"accepted-v1".equals(receipts.get(0))) return Reply.REFUSED;
        String claim = claims.size() == 1 ? claims.get(0) : "";
        return new Reply(Kind.ARRIVED, claim.matches("[a-f0-9]{64}") ? claim : null, offers.contains("ended"));
    }

    public static CompletableFuture<Reply> send(String json) {
        if (json == null || json.length() > MOST) return CompletableFuture.completedFuture(Reply.REFUSED);
        return CompletableFuture.supplyAsync(() -> {
            HttpsURLConnection connection = null;
            try {
                byte[] body = json.getBytes(StandardCharsets.UTF_8);
                if (body.length > MOST) return Reply.REFUSED;
                connection = (HttpsURLConnection) new URL("https://" + HOST + "/v1/flights").openConnection();
                connection.setConnectTimeout(6000);
                connection.setReadTimeout(15000);
                connection.setInstanceFollowRedirects(false);
                connection.setUseCaches(false);
                connection.setRequestMethod("POST");
                connection.setRequestProperty("Content-Type", "application/json");
                connection.setRequestProperty("X-Antimatter-Cape", "request-v1");
                connection.setFixedLengthStreamingMode(body.length);
                connection.setDoOutput(true);
                try (OutputStream out = connection.getOutputStream()) { out.write(body); }
                return reply(connection.getResponseCode(), headers(connection, "X-Antimatter-Receipt"),
                        headers(connection, "X-Antimatter-Cape-Claim"), headers(connection, "X-Antimatter-Cape-Offer"));
            } catch (Exception | LinkageError failure) {
                return Reply.UNREACHABLE;
            } finally {
                if (connection != null) connection.disconnect();
            }
        });
    }
}
