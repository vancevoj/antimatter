package rip.antimatter.discord;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;

/** Against a small Discord of our own. */
@DisabledOnOs(OS.WINDOWS)
class DiscordPipeTest {
    private record Message(int kind, String json) {
    }

    private static Message read(SocketChannel c) throws IOException {
        ByteBuffer head = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN);
        while (head.hasRemaining()) if (c.read(head) < 0) throw new IOException("closed");
        head.flip();
        int kind = head.getInt();
        ByteBuffer body = ByteBuffer.allocate(head.getInt());
        while (body.hasRemaining()) c.read(body);
        return new Message(kind, new String(body.array(), StandardCharsets.UTF_8));
    }

    private static void write(SocketChannel c, int kind, String json) throws IOException {
        byte[] b = json.getBytes(StandardCharsets.UTF_8);
        c.write(ByteBuffer.allocate(8 + b.length).order(ByteOrder.LITTLE_ENDIAN).putInt(kind).putInt(b.length).put(b).flip());
    }

    @Test
    void itSaysHelloAndThenWhatIsPlayed(@TempDir Path folder) throws Exception {
        Path file = folder.resolve("discord-ipc-3");
        try (var server = ServerSocketChannel.open(StandardProtocolFamily.UNIX)) {
            server.bind(UnixDomainSocketAddress.of(file));
            var heard = CompletableFuture.supplyAsync(() -> {
                try (SocketChannel c = server.accept()) {
                    Message hello = read(c);
                    write(c, 1, "{\"evt\":\"READY\"}");
                    Message activity = read(c);
                    write(c, 3, "{\"still\":1}"); // a question in between
                    Message pong = read(c);
                    write(c, 1, "{}");
                    return List.of(hello, activity, pong);
                } catch (IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
            });
            try (var pipe = DiscordPipe.open(List.of(folder.resolve("discord-ipc-0"), file), "42")) {
                pipe.show(new Presence(Presence.TOGETHER, "26.4.1", 1234), 99);
            }
            var all = heard.get();
            assertEquals(new Message(0, "{\"v\":1,\"client_id\":\"42\"}"), all.get(0));
            assertEquals(new Message(4, "{\"still\":1}"), all.get(2));
            assertEquals(1, all.get(1).kind());
            JsonObject o = JsonParser.parseString(all.get(1).json()).getAsJsonObject();
            assertEquals("SET_ACTIVITY", o.get("cmd").getAsString());
            JsonObject args = o.getAsJsonObject("args"), activity = args.getAsJsonObject("activity");
            assertEquals(99, args.get("pid").getAsLong());
            // Nothing else: no server, no world, no name of the player.
            assertEquals(Set.of("details", "state", "timestamps", "assets", "buttons"), activity.keySet());
            assertEquals("Multiplayer", activity.get("details").getAsString());
            assertEquals("https://antimatter.rip/icon-180.png", activity.getAsJsonObject("assets").get("large_image").getAsString(), "Antimatter's logo");
            assertEquals("Minecraft 26.4.1", activity.get("state").getAsString());
        }
    }

    @Test
    void withoutDiscordNothingHappens(@TempDir Path folder) {
        assertThrows(IOException.class, () -> DiscordPipe.open(List.of(folder.resolve("discord-ipc-0")), "42"));
    }
}
