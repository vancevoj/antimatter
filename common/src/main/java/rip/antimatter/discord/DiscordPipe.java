package rip.antimatter.discord;

import rip.antimatter.early.Old;

import java.io.Closeable;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The line to the Discord program on this computer: a named pipe of Windows. Elsewhere it is a socket file, which Java 8 cannot open. Every message is two little-endian
 * numbers, its kind and its length, and then JSON. Discord answers each one, so a message is always followed by reading its answer.
 */
final class DiscordPipe implements Closeable {
    private static final int HELLO = 0, MESSAGE = 1, CLOSE = 2, PING = 3, PONG = 4, MOST = 1 << 20;
    private static final String SYSTEM = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);

    private final RandomAccessFile pipe;
    private int number;

    private DiscordPipe(RandomAccessFile pipe) {
        this.pipe = pipe;
    }

    static boolean there() {
        return SYSTEM.startsWith("windows");
    }

    /** Where Discord can be. */
    static List<String> places() {
        List<String> out = new ArrayList<>();
        String lab = System.getProperty("antimatter.lab.discord");
        if (lab != null) return Old.list(lab);
        for (int i = 0; i < 10; i++) out.add("\\\\.\\pipe\\discord-ipc-" + i);
        return out;
    }

    static DiscordPipe open(List<String> places, String application) throws IOException {
        for (String p : places) {
            DiscordPipe d = null;
            try {
                d = new DiscordPipe(new RandomAccessFile(p, "rw"));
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
            ByteBuffer head = ByteBuffer.wrap(read(8)).order(ByteOrder.LITTLE_ENDIAN);
            int answer = head.getInt(), length = head.getInt();
            if (length < 0 || length > MOST) throw new IOException("an answer that is no answer");
            byte[] words = read(length);
            if (answer == CLOSE) throw new IOException("it refused: " + new String(words, StandardCharsets.UTF_8));
            if (answer != PING) return;
            write(PONG, words);
        }
    }

    private void write(int kind, byte[] words) throws IOException {
        byte[] b = new byte[8 + words.length];
        ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).putInt(kind).putInt(words.length).put(words);
        pipe.write(b);
    }

    private byte[] read(int length) throws IOException {
        byte[] b = new byte[length];
        pipe.readFully(b);
        return b;
    }

    @Override public void close() throws IOException {
        pipe.close();
    }
}
