package rip.antimatter.early;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.GZIPInputStream;

/**
 * The data behind the early world and server lists, read the way the game stores it: level.dat (gzipped NBT) of every
 * folder in saves/ with its icon.png, servers.dat (plain NBT) with each server's stored icon, and the server list ping
 * (the status handshake every client sends from its multiplayer screen) on a small background pool. Read only; the
 * game itself writes these files.
 */
final class NavData {
    private NavData() {
    }

    // ---------------------------------------------------------------- NBT

    @SuppressWarnings("unchecked")
    static Map<String, Object> readNbt(InputStream raw) throws IOException {
        DataInputStream in = new DataInputStream(new BufferedInputStream(raw));
        int type = in.readUnsignedByte();
        if (type != 10) {
            throw new IOException("not a compound");
        }
        in.readUTF();
        return (Map<String, Object>) tag(in, 10, 0);
    }

    private static Object tag(DataInputStream in, int type, int depth) throws IOException {
        if (depth > 64) {
            throw new IOException("too deep");
        }
        switch (type) {
            case 1:
                return in.readByte();
            case 2:
                return in.readShort();
            case 3:
                return in.readInt();
            case 4:
                return in.readLong();
            case 5:
                return in.readFloat();
            case 6:
                return in.readDouble();
            case 7: {
                byte[] b = new byte[in.readInt()];
                in.readFully(b);
                return b;
            }
            case 8:
                return in.readUTF();
            case 9: {
                int et = in.readUnsignedByte(), n = in.readInt();
                List<Object> l = new ArrayList<>();
                for (int i = 0; i < n; i++) {
                    l.add(tag(in, et, depth + 1));
                }
                return l;
            }
            case 10: {
                Map<String, Object> m = new HashMap<>();
                while (true) {
                    int t = in.readUnsignedByte();
                    if (t == 0) {
                        return m;
                    }
                    String name = in.readUTF();
                    m.put(name, tag(in, t, depth + 1));
                }
            }
            case 11: {
                int n = in.readInt();
                int[] a = new int[n];
                for (int i = 0; i < n; i++) {
                    a[i] = in.readInt();
                }
                return a;
            }
            case 12: {
                int n = in.readInt();
                long[] a = new long[n];
                for (int i = 0; i < n; i++) {
                    a[i] = in.readLong();
                }
                return a;
            }
            default:
                throw new IOException("tag " + type);
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> compound(Map<String, Object> m, String key) {
        Object o = m == null ? null : m.get(key);
        return o instanceof Map ? (Map<String, Object>) o : null;
    }

    private static long num(Map<String, Object> m, String key, long def) {
        Object o = m == null ? null : m.get(key);
        return o instanceof Number ? ((Number) o).longValue() : def;
    }

    private static String str(Map<String, Object> m, String key, String def) {
        Object o = m == null ? null : m.get(key);
        return o instanceof String ? (String) o : def;
    }

    // ---------------------------------------------------------------- worlds

    static final class World {
        private final String id;
        private final String name;
        private final long lastPlayed;
        private final int gameType;
        private final boolean hardcore;
        private final boolean commands;
        private final String version;
        private final Path icon;

        public World(String id, String name, long lastPlayed, int gameType, boolean hardcore, boolean commands, String version, Path icon) {
            this.id = id;
            this.name = name;
            this.lastPlayed = lastPlayed;
            this.gameType = gameType;
            this.hardcore = hardcore;
            this.commands = commands;
            this.version = version;
            this.icon = icon;
        }

        public String id() { return id; }
        public String name() { return name; }
        public long lastPlayed() { return lastPlayed; }
        public int gameType() { return gameType; }
        public boolean hardcore() { return hardcore; }
        public boolean commands() { return commands; }
        public String version() { return version; }
        public Path icon() { return icon; }

        @Override public boolean equals(Object value) {
            if (value == this) return true;
            if (!(value instanceof World)) return false;
            World that = (World) value;
            return java.util.Objects.equals(this.id, that.id)
                    && java.util.Objects.equals(this.name, that.name)
                    && this.lastPlayed == that.lastPlayed
                    && this.gameType == that.gameType
                    && this.hardcore == that.hardcore
                    && this.commands == that.commands
                    && java.util.Objects.equals(this.version, that.version)
                    && java.util.Objects.equals(this.icon, that.icon);
        }

        @Override public int hashCode() {
            return java.util.Objects.hash(this.id, this.name, this.lastPlayed, this.gameType, this.hardcore, this.commands, this.version, this.icon);
        }

    }

    /** Warm the file system cache around the selected save while the client is still opening.
     * The real save handler opens the world after mods finish, with its normal locks and events. */
    static void warm(String id) {
        if (id==null || id.isEmpty() || id.contains("/") || id.contains("\\") || id.equals(".") || id.equals("..")) return;
        Path save=rip.antimatter.early.Instant.gameDir().resolve("saves").resolve(id);
        if (Files.isSymbolicLink(save)) return;
        Path level=save.resolve("level.dat");
        if (!Files.isRegularFile(level,LinkOption.NOFOLLOW_LINKS)) return;
        try (InputStream in=new GZIPInputStream(Files.newInputStream(level))) {
            Map<String,Object> data=compound(readNbt(in),"Data");
            int x=(int)num(data,"SpawnX",0)>>9, z=(int)num(data,"SpawnZ",0)>>9;
            Path dir=save.resolve("region");
            if (Files.isSymbolicLink(dir)) return;
            byte[] block=new byte[32768];
            for (int side=0;side<9;side++) {
                Path file=dir.resolve("r."+(x+side%3-1)+"."+(z+side/3-1)+".mca");
                if (!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)) continue;
                try (InputStream region=Files.newInputStream(file)) {
                    for (int i=0;i<(side==4?128:8);i++) if (region.read(block)<0) break;
                }
            }
        } catch (IOException | RuntimeException ignored) { /* the save handler validates the selection */ }
    }

    /** The folders of saves/ that have a level.dat, newest played first (LevelSummary's order). */
    static List<World> worlds(Path saves) {
        List<World> out = new ArrayList<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(saves)) {
            for (Path d : ds) {
                Path level = d.resolve("level.dat");
                if (!Files.isRegularFile(level)) {
                    continue;
                }
                try (InputStream in = new GZIPInputStream(Files.newInputStream(level))) {
                    Map<String, Object> data = compound(readNbt(in), "Data");
                    Map<String, Object> ver = compound(data, "Version");
                    out.add(new World(d.getFileName().toString(), str(data, "LevelName", ""), num(data, "LastPlayed", -1),
                            (int) num(data, "GameType", 0), num(data, "hardcore", 0) != 0, num(data, "allowCommands", 0) != 0,
                            str(ver, "Name", ""), d.resolve("icon.png")));
                } catch (IOException | RuntimeException e) {
                    out.add(new World(d.getFileName().toString(), d.getFileName().toString(), -1, 0, false, false, "", d.resolve("icon.png")));
                }
            }
        } catch (IOException ignored) {
            // no saves folder yet
        }
        out.sort((a, b) -> {
            int c = Long.compare(b.lastPlayed(), a.lastPlayed());
            return c != 0 ? c : a.id().compareTo(b.id());
        });
        return out;
    }

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withZone(ZoneId.systemDefault());

    static String date(long millis) {
        return DATE.format(Instant.ofEpochMilli(millis));
    }

    /** LevelSummary.getInfo, plain: game mode (hardcore), cheats, version. */
    static String info(VanillaTitle t, World w) {
        String[] modes = {"survival", "creative", "adventure", "spectator"};
        StringBuilder b = new StringBuilder(w.hardcore() ? t.tr("gameMode.hardcore")
                : t.tr("gameMode." + modes[Math.max(0, Math.min(3, w.gameType()))]));
        if (w.commands()) {
            b.append(", ").append(t.tr("selectWorld.commands"));
        }
        if (!w.version().isEmpty()) {
            b.append(", ").append(t.tr("selectWorld.version")).append(' ').append(w.version());
        }
        return b.toString();
    }

    /** The world's icon as a texture key (its own icon.png, else the game's unknown-server picture). */
    static String worldIcon(NavGui g, World w) {
        String key = "antimatter:world/" + w.id();
        if (!g.hasTexture(key)) {
            VanillaTitle.Img img = null;
            try {
                if (Files.isRegularFile(w.icon()) && Files.size(w.icon()) < 1_000_000) {
                    img = VanillaTitle.decodeImage(Files.readAllBytes(w.icon()));
                }
            } catch (Throwable ignored) {
                // no icon
            }
            g.putTexture(key, img);
        }
        int[] t = g.texture(key);
        return t != null ? key : "textures/misc/unknown_server.png";
    }

    // ---------------------------------------------------------------- servers

    static final class Server {
        final String name, ip;
        final byte[] storedIcon;
        volatile String motd, players = "", favicon;
        volatile int ping = -2; // -2 not yet, -1 pinging, -3 failed, else ms
        volatile long since = System.nanoTime();

        Server(String name, String ip, byte[] icon) {
            this.name = name;
            this.ip = ip;
            this.storedIcon = icon;
        }

        String name() {
            return name;
        }

        String ip() {
            return ip;
        }

        String motd(VanillaTitle t) {
            String m = motd;
            if (m != null) {
                return m;
            }
            return ping == -3 ? t.tr("multiplayer.status.cannot_connect") : t.tr("multiplayer.status.pinging");
        }

        String players() {
            return players;
        }

        /** ServerSelectionList's ping icon: animated while pinging, bars by latency, a cross when unreachable. */
        String pingSprite() {
            int p = ping;
            if (p == -3) {
                return "server_list/unreachable";
            }
            if (p < 0) {
                int f = (int) ((System.nanoTime() / 100_000_000L) % 8);
                return "server_list/pinging_" + (f > 4 ? 8 - f : f + 1);
            }
            return "server_list/ping_" + (p < 150 ? 5 : p < 300 ? 4 : p < 600 ? 3 : p < 1000 ? 2 : 1);
        }
    }

    static List<Server> servers(Path file) {
        List<Server> out = new ArrayList<>();
        if (!Files.isRegularFile(file)) {
            return out;
        }
        try (InputStream in = Files.newInputStream(file)) {
            Object list = readNbt(in).get("servers");
            if (list instanceof List<?>) {
                List<?> l = (List<?>) list;
                for (Object o : l) {
                    if (o instanceof Map<?, ?>) {
                        Map<?, ?> m = (Map<?, ?>) o;
                        @SuppressWarnings("unchecked")
                        Map<String, Object> s = (Map<String, Object>) m;
                        byte[] icon = null;
                        String b64 = str(s, "icon", null);
                        if (b64 != null) {
                            try {
                                icon = Base64.getDecoder().decode(b64);
                            } catch (IllegalArgumentException ignored) {
                                // no icon
                            }
                        }
                        out.add(new Server(str(s, "name", ""), str(s, "ip", ""), icon));
                    }
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // an empty list
        }
        return out;
    }

    static String serverIcon(NavGui g, Server s) {
        String fav = s.favicon;
        String key = "antimatter:server/" + s.ip + "/" + (fav == null ? "stored" : Integer.toHexString(fav.hashCode()));
        if (!g.hasTexture(key)) {
            VanillaTitle.Img img = null;
            try {
                byte[] png = fav != null ? Base64.getDecoder().decode(fav) : s.storedIcon;
                if (png != null) {
                    img = VanillaTitle.decodeImage(png);
                }
            } catch (Throwable ignored) {
                // no icon
            }
            g.putTexture(key, img);
        }
        return g.texture(key) != null ? key : "textures/misc/unknown_server.png";
    }

    // ---------------------------------------------------------------- ping

    private static final ExecutorService PINGS = Executors.newFixedThreadPool(3, r -> {
        Thread t = new Thread(r, "antimatter-early-ping");
        t.setDaemon(true);
        return t;
    });

    /** The game's protocol version, sent in the status handshake (servers answer the status of any version). */
    private static final int PROTOCOL = 340;

    static void ping(Server s) {
        if (s.ping == -1) {
            return;
        }
        s.ping = -1;
        s.motd = null;
        PINGS.execute(() -> {
            try {
                status(s);
            } catch (Throwable t) {
                s.ping = -3;
                s.players = "";
            }
        });
    }

    private static void status(Server s) throws IOException {
        String host = s.ip.trim();
        int port = 25565;
        int colon = host.lastIndexOf(':');
        if (colon > 0 && host.indexOf(':') == colon) {
            port = Integer.parseInt(host.substring(colon + 1));
            host = host.substring(0, colon);
        } else if (colon < 0) {
            String[] srv = srv(host);
            if (srv != null) {
                host = srv[0];
                port = Integer.parseInt(srv[1]);
            }
        }
        try (Socket sock = new Socket()) {
            sock.connect(new InetSocketAddress(host, port), 5000);
            sock.setSoTimeout(5000);
            DataOutputStream out = new DataOutputStream(sock.getOutputStream());
            DataInputStream in = new DataInputStream(new BufferedInputStream(sock.getInputStream()));
            ByteArrayOutputStream hs = new ByteArrayOutputStream();
            DataOutputStream h = new DataOutputStream(hs);
            varInt(h, 0);
            varInt(h, PROTOCOL);
            byte[] hb = host.getBytes(StandardCharsets.UTF_8);
            varInt(h, hb.length);
            h.write(hb);
            h.writeShort(port);
            varInt(h, 1);
            packet(out, hs.toByteArray());
            packet(out, new byte[]{0});
            out.flush();
            readVarInt(in);
            if (readVarInt(in) != 0) {
                throw new IOException("bad status");
            }
            byte[] js = new byte[readVarInt(in)];
            in.readFully(js);
            long t0 = System.nanoTime();
            ByteArrayOutputStream ps = new ByteArrayOutputStream();
            DataOutputStream p = new DataOutputStream(ps);
            varInt(p, 1);
            p.writeLong(t0);
            packet(out, ps.toByteArray());
            out.flush();
            readVarInt(in);
            readVarInt(in);
            in.readLong();
            int ms = (int) ((System.nanoTime() - t0) / 1_000_000L);
            JsonObject o = new JsonParser().parse(new String(js, StandardCharsets.UTF_8)).getAsJsonObject();
            s.motd = o.has("description") ? plain(o.get("description")) : "";
            if (o.has("players")) {
                JsonObject pl = o.getAsJsonObject("players");
                s.players = pl.get("online").getAsInt() + "/" + pl.get("max").getAsInt();
            }
            if (o.has("favicon")) {
                String f = o.get("favicon").getAsString();
                if (f.startsWith("data:image/png;base64,")) {
                    s.favicon = f.substring("data:image/png;base64,".length()).replace("\n", "");
                }
            }
            s.ping = ms;
        }
    }

    /** The Minecraft SRV record, through the JDK's DNS provider when it is there. */
    private static String[] srv(String host) {
        try {
            java.util.Hashtable<String, String> env = new java.util.Hashtable<>();
            env.put("java.naming.factory.initial", "com.sun.jndi.dns.DnsContextFactory");
            env.put("java.naming.provider.url", "dns:");
            env.put("com.sun.jndi.dns.timeout.retries", "1");
            javax.naming.directory.DirContext ctx = new javax.naming.directory.InitialDirContext(env);
            javax.naming.directory.Attribute a = ctx.getAttributes("_minecraft._tcp." + host, new String[]{"SRV"}).get("srv");
            if (a == null) {
                return null;
            }
            String[] parts = a.get().toString().split(" ");
            String target = parts[3].endsWith(".") ? parts[3].substring(0, parts[3].length() - 1) : parts[3];
            return new String[]{target, parts[2]};
        } catch (Throwable t) {
            return null;
        }
    }

    /** A text component as plain text (legacy colour codes dropped). */
    static String plain(JsonElement e) {
        StringBuilder b = new StringBuilder();
        flatten(e, b);
        return b.toString().replaceAll("§.", "");
    }

    private static void flatten(JsonElement e, StringBuilder b) {
        if (e == null || e.isJsonNull()) {
            return;
        }
        if (e.isJsonPrimitive()) {
            b.append(e.getAsString());
        } else if (e.isJsonArray()) {
            for (JsonElement x : (JsonArray) e) {
                flatten(x, b);
            }
        } else {
            JsonObject o = e.getAsJsonObject();
            if (o.has("text")) {
                b.append(o.get("text").getAsString());
            }
            if (o.has("extra")) {
                flatten(o.get("extra"), b);
            }
        }
    }

    private static void packet(DataOutputStream out, byte[] body) throws IOException {
        varInt(out, body.length);
        out.write(body);
    }

    private static void varInt(DataOutputStream out, int v) throws IOException {
        while ((v & ~0x7F) != 0) {
            out.writeByte((v & 0x7F) | 0x80);
            v >>>= 7;
        }
        out.writeByte(v);
    }

    private static int readVarInt(DataInputStream in) throws IOException {
        int v = 0, n = 0;
        while (true) {
            int b = in.readUnsignedByte();
            v |= (b & 0x7F) << (7 * n++);
            if (n > 5) {
                throw new IOException("varint");
            }
            if ((b & 0x80) == 0) {
                return v;
            }
        }
    }
}
