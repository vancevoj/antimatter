package rip.antimatter.start;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

/**
 * The title as it was at the last start next to the same mods: everything on it but what lies behind it, with the buttons other mods have put there.
 * Nobody can know those before the mods run, so the next start shows this until the real title is there.
 */
final class StartShot {
    /** A button: its place in the interface's units. id: what the early title calls it, "@..." for one only the game knows. */
    record Spot(String id, int x, int y, int w, int h) {
    }

    /** A piece of the picture in pixels of the window: red, green, blue, alpha, top row first. */
    record Piece(int x, int y, int w, int h, byte[] rgba) {
    }

    private static final int MAGIC = 0x414D5431, TILE = 64, KEPT = 4, LIMIT = 16384;

    final int width, height, scale;
    /** Whether the panorama lies behind it, and the yellow line beside the logo is missing. */
    final boolean behind, splash;
    final List<Spot> spots;
    final List<Piece> pieces;
    /** The buttons again with the mouse on them, as many as there are spots; null: it looks the same. */
    final List<Piece> lit;

    StartShot(int width, int height, int scale, boolean behind, boolean splash, List<Spot> spots, List<Piece> pieces, List<Piece> lit) {
        this.width = width;
        this.height = height;
        this.scale = scale;
        this.behind = behind;
        this.splash = splash;
        this.spots = List.copyOf(spots);
        this.pieces = List.copyOf(pieces);
        this.lit = new ArrayList<>(lit);
    }

    boolean fits(int w, int h, int s) {
        return width == w && height == h && scale == s;
    }

    /** Whether something is drawn at this place, in pixels. */
    boolean solid(int px, int py) {
        for (Piece p : pieces) if (px >= p.x && py >= p.y && px < p.x + p.w && py < p.y + p.h) return p.rgba[((py - p.y) * p.w + px - p.x) * 4 + 3] != 0;
        return false;
    }

    /** One of Minecraft's own buttons looks the same with the mouse on it: a window of another mod lies over it. */
    boolean covered() {
        for (int i = 0; i < spots.size(); i++) if (spots.get(i).id.startsWith("menu.") && lit.get(i) == null) return true;
        return false;
    }

    // ---- made

    /** From what the card has drawn on nothing, where every colour is already as weak as it is clear, to colours of their own. As alpha, blue, green, red. */
    static void straight(int[] px) {
        for (int i = 0; i < px.length; i++) {
            int c = px[i], a = c >>> 24;
            if (a == 255) continue;
            px[i] = a == 0 ? 0 : a << 24 | Math.min(255, ((c >> 16 & 255) * 255 + a / 2) / a) << 16 | Math.min(255, ((c >> 8 & 255) * 255 + a / 2) / a) << 8 | Math.min(255, ((c & 255) * 255 + a / 2) / a);
        }
    }

    /** plain, lit: {@link #straight}. */
    static StartShot of(int width, int height, int scale, boolean behind, boolean splash, List<Spot> spots, int[] plain, int[] lit) {
        List<Piece> shines = new ArrayList<>();
        for (Spot s : spots) {
            int x = Math.clamp((long) s.x * scale, 0, width), y = Math.clamp((long) s.y * scale, 0, height), r = Math.clamp((long) (s.x + s.w) * scale, x, width), b = Math.clamp((long) (s.y + s.h) * scale, y, height);
            boolean same = true;
            for (int row = y; row < b && same; row++) same = Arrays.equals(plain, row * width + x, row * width + r, lit, row * width + x, row * width + r);
            shines.add(same ? null : cut(lit, width, x, y, r - x, b - y));
        }
        return new StartShot(width, height, scale, behind, splash, spots, pieces(plain, width, height), shines);
    }

    /** What is drawn, in few rectangles: most of a title is empty. */
    private static List<Piece> pieces(int[] px, int width, int height) {
        int across = (width + TILE - 1) / TILE, down = (height + TILE - 1) / TILE;
        boolean[] full = new boolean[across * down];
        for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) if (px[y * width + x] >>> 24 != 0) full[y / TILE * across + x / TILE] = true;
        List<Piece> all = new ArrayList<>();
        for (int y = 0; y < down; y++) for (int x = 0; x < across; x++) {
            if (!full[y * across + x]) continue;
            int r = x, b = y + 1;
            while (r < across && full[y * across + r]) r++;
            for (boolean whole = true; b < down && whole; ) {
                for (int i = x; i < r && whole; i++) whole = full[b * across + i];
                if (whole) b++;
            }
            for (int j = y; j < b; j++) Arrays.fill(full, j * across + x, j * across + r, false);
            all.add(cut(px, width, x * TILE, y * TILE, Math.min(r * TILE, width) - x * TILE, Math.min(b * TILE, height) - y * TILE));
        }
        return all;
    }

    private static Piece cut(int[] px, int width, int x, int y, int w, int h) {
        byte[] b = new byte[w * h * 4];
        for (int j = 0, o = 0; j < h; j++) for (int i = 0; i < w; i++) {
            int c = px[(y + j) * width + x + i];
            b[o++] = (byte) c;
            b[o++] = (byte) (c >> 8);
            b[o++] = (byte) (c >> 16);
            b[o++] = (byte) (c >> 24);
        }
        return new Piece(x, y, w, h, b);
    }

    // ---- kept

    /** Where the pictures of one installation lie, one for every size of the window. key: what a picture depends on besides; another one makes all of them worthless. */
    record Shelf(Path folder, String key) {
        /** who: the versions, the mods and the player. Language and resource packs are read from the options as they are now. */
        static Shelf of(Path game, String who) {
            StringBuilder all = new StringBuilder(who);
            try {
                for (String l : Files.readAllLines(game.resolve("options.txt"))) if (l.startsWith("lang:") || l.startsWith("resourcePacks:") || l.startsWith("forceUnicodeFont:")) all.append('\n').append(l);
            } catch (IOException none) {
                // as it comes
            }
            return new Shelf(game.resolve(".antimatter").resolve("title"), java.util.UUID.nameUUIDFromBytes(all.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString());
        }

        boolean any() {
            return Files.isDirectory(folder);
        }

        /** The one shown last: most likely the window has this size again. Null: there is none. */
        StartShot newest() {
            Path best = null;
            try (DirectoryStream<Path> d = Files.newDirectoryStream(folder, "*.title")) {
                for (Path p : d) if (best == null || p.toFile().lastModified() > best.toFile().lastModified()) best = p;
            } catch (IOException none) {
                return null;
            }
            return best == null ? null : open(best);
        }

        /** The same picture as the one that lies there: it is the newest now. */
        void again(int w, int h) {
            file(w, h).toFile().setLastModified(System.currentTimeMillis());
        }

        private StartShot open(Path f) {
            try (DataInputStream in = new DataInputStream(new BufferedInputStream(new InflaterInputStream(Files.newInputStream(f)), 1 << 16))) {
                return read(in, key);
            } catch (IOException | RuntimeException broken) {
                return null;
            }
        }

        private Path file(int w, int h) {
            return folder.resolve(w + "x" + h + ".title");
        }

        /** The picture for this window, or null. */
        StartShot take(int w, int h, int scale) {
            Path f = file(w, h);
            StartShot s = Files.isRegularFile(f) ? open(f) : null;
            return s != null && s.fits(w, h, scale) ? s : null;
        }

        void put(StartShot s) throws IOException {
            Files.createDirectories(folder);
            Path f = file(s.width, s.height), t = folder.resolve(f.getFileName() + ".new");
            try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new DeflaterOutputStream(Files.newOutputStream(t), new Deflater(Deflater.BEST_SPEED)), 1 << 16))) {
                s.write(out, key);
            }
            Files.move(t, f, StandardCopyOption.REPLACE_EXISTING);
            List<Path> all = new ArrayList<>();
            try (DirectoryStream<Path> d = Files.newDirectoryStream(folder, "*.title")) {
                d.forEach(all::add);
            }
            all.sort(Comparator.comparingLong((Path p) -> p.toFile().lastModified()).reversed());
            for (int i = KEPT; i < all.size(); i++) Files.deleteIfExists(all.get(i));
        }
    }

    private void write(DataOutputStream out, String key) throws IOException {
        out.writeInt(MAGIC);
        out.writeUTF(key);
        out.writeInt(width);
        out.writeInt(height);
        out.writeInt(scale);
        out.writeBoolean(behind);
        out.writeBoolean(splash);
        out.writeInt(spots.size());
        for (Spot s : spots) {
            out.writeUTF(s.id);
            out.writeInt(s.x);
            out.writeInt(s.y);
            out.writeInt(s.w);
            out.writeInt(s.h);
        }
        for (Piece p : lit) write(out, p);
        out.writeInt(pieces.size());
        for (Piece p : pieces) write(out, p);
    }

    private static void write(DataOutputStream out, Piece p) throws IOException {
        out.writeBoolean(p != null);
        if (p == null) return;
        out.writeInt(p.x);
        out.writeInt(p.y);
        out.writeInt(p.w);
        out.writeInt(p.h);
        out.write(p.rgba);
    }

    private static StartShot read(DataInputStream in, String key) throws IOException {
        if (in.readInt() != MAGIC || !in.readUTF().equals(key)) return null;
        int w = number(in, LIMIT), h = number(in, LIMIT), scale = number(in, 64);
        boolean behind = in.readBoolean(), splash = in.readBoolean();
        List<Spot> spots = new ArrayList<>();
        for (int n = number(in, 4096); n > 0; n--) spots.add(new Spot(in.readUTF(), in.readInt(), in.readInt(), in.readInt(), in.readInt()));
        List<Piece> lit = new ArrayList<>(), pieces = new ArrayList<>();
        for (int i = 0; i < spots.size(); i++) lit.add(piece(in, w, h));
        for (int n = number(in, 1 << 20); n > 0; n--) pieces.add(piece(in, w, h));
        return new StartShot(w, h, scale, behind, splash, spots, pieces, lit);
    }

    private static Piece piece(DataInputStream in, int width, int height) throws IOException {
        if (!in.readBoolean()) return null;
        int x = number(in, width), y = number(in, height), w = number(in, width - x), h = number(in, height - y);
        byte[] b = new byte[w * h * 4];
        in.readFully(b);
        return new Piece(x, y, w, h, b);
    }

    private static int number(DataInputStream in, int most) throws IOException {
        int n = in.readInt();
        if (n < 0 || n > most) throw new IOException("not a picture of a title");
        return n;
    }

    /** The mods that are installed, by names and sizes of their files: a mod more or less, or another version of one, can change the title. */
    static String mods(Path folder) {
        List<String> all = new ArrayList<>();
        try (DirectoryStream<Path> d = Files.newDirectoryStream(folder)) {
            for (Path p : d) all.add(p.getFileName() + " " + Files.size(p));
        } catch (IOException none) {
            // they lie somewhere else
        }
        all.sort(null);
        return String.join("\n", all) + "\n" + System.getProperty("fabric.addMods", "");
    }
}
