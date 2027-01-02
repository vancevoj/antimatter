package rip.antimatter.discord;

import com.sun.jna.LastErrorException;
import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.NativeLong;
import rip.antimatter.early.Old;

import java.io.Closeable;
import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The line to the Discord program on this computer: a named pipe on Windows, a socket file elsewhere. Every message is two little-endian
 * numbers, its kind and its length, and then JSON. Discord answers each one, so a message is always followed by reading its answer.
 */
final class DiscordPipe implements Closeable {
    private static final int HELLO = 0, MESSAGE = 1, CLOSE = 2, PING = 3, PONG = 4, MOST = 1 << 20;
    private static final String SYSTEM = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);

    /** Java 8 has no socket files. The system's own functions do, and the game brings what is needed to call them. */
    public interface Unix extends Library {
        int socket(int family, int kind, int protocol) throws LastErrorException;

        int connect(int socket, byte[] place, int length) throws LastErrorException;

        NativeLong write(int socket, byte[] words, NativeLong length) throws LastErrorException;

        NativeLong read(int socket, byte[] words, NativeLong length) throws LastErrorException;

        int close(int socket) throws LastErrorException;
    }

    /** Only once somebody wants it. */
    private static final class Unixes {
        static final Unix C = (Unix) Native.loadLibrary("c", Unix.class);
    }

    private final int socket;
    private final RandomAccessFile pipe;
    private int number;

    private DiscordPipe(int socket, RandomAccessFile pipe) {
        this.socket = socket;
        this.pipe = pipe;
    }

    static boolean there() {
        return true;
    }

    /** Where Discord can be, also as a Flatpak or Snap. */
    static List<String> places() {
        List<String> out = new ArrayList<>();
        String lab = System.getProperty("antimatter.lab.discord");
        if (lab != null) return Old.list(lab);
        if (SYSTEM.startsWith("windows")) {
            for (int i = 0; i < 10; i++) out.add("\\\\.\\pipe\\discord-ipc-" + i);
            return out;
        }
        List<String> folders = new ArrayList<>();
        for (String name : Old.list("XDG_RUNTIME_DIR", "TMPDIR", "TMP", "TEMP")) {
            String folder = System.getenv(name);
            if (folder != null && !folder.isEmpty() && !folders.contains(folder)) folders.add(folder);
        }
        if (!folders.contains("/tmp")) folders.add("/tmp");
        for (String folder : folders) {
            for (String inside : Old.list("", "app/com.discordapp.Discord/", "app/com.discordapp.DiscordCanary/", "app/dev.vencord.Vesktop/", "snap.discord/", "snap.discord-canary/")) {
                for (int i = 0; i < 10; i++) out.add(folder + (folder.endsWith("/") ? "" : "/") + inside + "discord-ipc-" + i);
            }
        }
        return out;
    }

    static DiscordPipe open(List<String> places, String application) throws IOException {
        boolean windows = SYSTEM.startsWith("windows");
        for (String p : places) {
            if (!windows && !new File(p).exists()) continue;
            DiscordPipe d = null;
            try {
                d = windows ? new DiscordPipe(-1, new RandomAccessFile(p, "rw")) : new DiscordPipe(reach(p), null);
                d.say(HELLO, "{\"v\":1,\"client_id\":\"" + application + "\"}");
                return d;
            } catch (IOException next) {
                if (d != null) d.close();
            }
        }
        throw new IOException("the program is not running");
    }

    /** macOS has the length of the address in front of its family, and less room for the path. */
    private static int reach(String path) throws IOException {
        boolean mac = SYSTEM.startsWith("mac");
        byte[] name = path.getBytes(StandardCharsets.UTF_8), place = new byte[mac ? 106 : 110];
        if (name.length > place.length - 3) throw new IOException("its path is too long");
        place[0] = (byte) (mac ? place.length : 1);
        place[1] = (byte) (mac ? 1 : 0);
        System.arraycopy(name, 0, place, 2, name.length);
        int s = -1;
        try {
            s = Unixes.C.socket(1, 1, 0);
            Unixes.C.connect(s, place, place.length);
            return s;
        } catch (LastErrorException refused) {
            shut(s);
            throw new IOException("no connection", refused);
        }
    }

    private static void shut(int socket) {
        try {
            if (socket >= 0) Unixes.C.close(socket);
        } catch (LastErrorException gone) {
            // It was closed already.
        }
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
        if (pipe != null) {
            pipe.write(b);
            return;
        }
        for (int done = 0; done < b.length; ) {
            byte[] rest = done == 0 ? b : java.util.Arrays.copyOfRange(b, done, b.length);
            long n;
            try {
                n = Unixes.C.write(socket, rest, new NativeLong(rest.length)).longValue();
            } catch (LastErrorException broken) {
                throw new IOException("it was closed", broken);
            }
            if (n <= 0) throw new EOFException("it was closed");
            done += n;
        }
    }

    private byte[] read(int length) throws IOException {
        byte[] b = new byte[length];
        if (pipe != null) {
            pipe.readFully(b);
            return b;
        }
        for (int done = 0; done < length; ) {
            byte[] part = new byte[length - done];
            long n;
            try {
                n = Unixes.C.read(socket, part, new NativeLong(part.length)).longValue();
            } catch (LastErrorException broken) {
                throw new IOException("it was closed", broken);
            }
            if (n <= 0) throw new EOFException("it was closed");
            System.arraycopy(part, 0, b, done, (int) n);
            done += n;
        }
        return b;
    }

    @Override public void close() throws IOException {
        if (pipe != null) pipe.close();
        else shut(socket);
    }
}
