package ee.vance.antimatter.bench;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** One press of a button sends one report. Nothing is sent by itself, and nothing is tried again by itself. */
public final class Upload {
    public static final String HOST = "vancevoj.com";
    private static final int MOST = 256 * 1024;

    public enum Kind { ARRIVED, REFUSED, UNREACHABLE }

    /** What came back. {@code claim}: the one-time code for a cape, or null; it stays in memory only. {@code ended}: there are no free capes any more. */
    public record Reply(Kind kind, String claim, boolean ended) {
        static final Reply REFUSED = new Reply(Kind.REFUSED, null, false), UNREACHABLE = new Reply(Kind.UNREACHABLE, null, false);

        @Override
        public String toString() {
            return "Reply";
        }
    }

    private Upload() {
    }

    static HttpRequest request(String json) {
        byte[] b = json.getBytes(StandardCharsets.UTF_8);
        if (b.length > MOST) throw new IllegalArgumentException("Report too large");
        return HttpRequest.newBuilder(URI.create("https://" + HOST + "/v1/flights")).timeout(Duration.ofSeconds(15)).header("Content-Type", "application/json").header("X-Antimatter-Cape", "request-v1")
                .POST(HttpRequest.BodyPublishers.ofByteArray(b)).build();
    }

    /** A full or resting service (429 and 5xx) counts as not reached: later it may work. */
    static Reply reply(int status, List<String> receipts, List<String> claims, List<String> offers) {
        if (status == 429 || status >= 500) return Reply.UNREACHABLE;
        if (status != 204 || receipts.size() != 1 || !"accepted-v1".equals(receipts.get(0))) return Reply.REFUSED;
        String claim = claims.size() == 1 ? claims.get(0) : "";
        return new Reply(Kind.ARRIVED, claim.matches("[a-f0-9]{64}") ? claim : null, offers.contains("ended"));
    }

    public static CompletableFuture<Reply> send(String json) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                var client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).connectTimeout(Duration.ofSeconds(6)).build();
                var answer = client.send(request(json), HttpResponse.BodyHandlers.discarding());
                return reply(answer.statusCode(), answer.headers().allValues("X-Antimatter-Receipt"), answer.headers().allValues("X-Antimatter-Cape-Claim"), answer.headers().allValues("X-Antimatter-Cape-Offer"));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return Reply.UNREACHABLE;
            } catch (Exception | LinkageError e) {
                return Reply.UNREACHABLE;
            }
        }).completeOnTimeout(Reply.UNREACHABLE, 20, TimeUnit.SECONDS);
    }
}
