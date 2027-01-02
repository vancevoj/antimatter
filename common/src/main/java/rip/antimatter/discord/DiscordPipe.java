package rip.antimatter.discord;

import java.io.Closeable;
import java.io.EOFException;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.net.UnixDomainSocketAddress;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The line to the Discord program on this computer: a named pipe on Windows, a socket file elsewhere. Every message is two little-endian
 * numbers, its kind and its length, and then JSON. Discord answers each one, so a message is always followed by reading its answer.
 */
final class DiscordPipe implements Closeable {
    private static final int HELLO = 0, MESSAGE = 1, CLOSE = 2, PING = 3, PONG = 4, MOST = 1 << 20;

    private final SocketChannel socket;
    private final RandomAccessFile pipe;
    private int number;

    private DiscordPipe(SocketChannel socket, RandomAccessFile pipe) {
        this.socket = socket;
        this.pipe = pipe;
    }

    /** Where Discord can be, also as a Flatpak or Snap. */
    static List<Path> places() {
        List<Path> out = new ArrayList<>();
        String lab = System.getProperty("antimatter.lab.discord");
        if (lab != null) return List.of(Path.of(lab));
        if (System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows")) {
            for (int i = 0; i < 10; i++) out.add(Path.of("\\\\.\\pipe\\discord-ipc-" + i));
            return out;
        }
        List<String> folders = new ArrayList<>();
        for (String name : List.of("XDG_RUNTIME_DIR", "TMPDIR", "TMP", "TEMP")) {
            String folder = System.getenv(name);
            if (folder != null && !folder.isEmpty() && !folders.contains(folder)) folders.add(folder);
        }
        if (!folders.contains("/tmp")) folders.add("/tmp");
        for (String folder : folders) {
            for (String inside : List.of("", "app/com.discordapp.Discord", "app/com.discordapp.DiscordCanary", "app/dev.vencord.Vesktop", "snap.discord", "snap.discord-canary")) {
                for (int i = 0; i < 10; i++) out.add(Path.of(folder, inside, "discord-ipc-" + i));
            }
        }
        return out;
    }

    static DiscordPipe open(List<Path> places, String application) throws IOException {
        boolean windows = !places.isEmpty() && places.get(0).toString().startsWith("\\\\");
        for (Path p : places) {
            if (!windows && !Files.exists(p)) continue;
            DiscordPipe d = null;
            try {
                d = windows ? new DiscordPipe(null, new RandomAccessFile(p.toString(), "rw")) : new DiscordPipe(SocketChannel.open(UnixDomainSocketAddress.of(p)), null);
                d.say(HELLO, "{\"v\":1,\"client_id\":\"" + application + "\"}");
                return d;
            } catch (IOException next) {
                if (d != null) d.close();
            }
        }
        throw new IOException("the program is not running");
    }

    void show(Presence p, long process) throws IOException {
        say(MESSAGE, p.json(process, ++number));
    }

    private void say(int kind, String json) throws IOException {
        write(kind, json.getBytes(StandardCharsets.UTF_8));
        while (true) {
            ByteBuffer head = read(8);
            int answer = head.getInt(), length = head.getInt();
            if (length < 0 || length > MOST) throw new IOException("an answer that is no answer");
            byte[] words = read(length).array();
            if (answer == CLOSE) throw new IOException("it refused: " + new String(words, StandardCharsets.UTF_8));
            if (answer != PING) return;
            write(PONG, words);
        }
    }

    private void write(int kind, byte[] words) throws IOException {
        ByteBuffer b = ByteBuffer.allocate(8 + words.length).order(ByteOrder.LITTLE_ENDIAN).putInt(kind).putInt(words.length).put(words).flip();
        if (pipe != null) pipe.write(b.array());
        else while (b.hasRemaining()) socket.write(b);
    }

    private ByteBuffer read(int length) throws IOException {
        ByteBuffer b = ByteBuffer.allocate(length).order(ByteOrder.LITTLE_ENDIAN);
        if (pipe != null) {
            pipe.readFully(b.array());
            return b;
        }
        while (b.hasRemaining()) if (socket.read(b) < 0) throw new EOFException("it was closed");
        return b.flip();
    }

    @Override
    public void close() throws IOException {
        if (pipe != null) pipe.close();
        else socket.close();
    }
}
