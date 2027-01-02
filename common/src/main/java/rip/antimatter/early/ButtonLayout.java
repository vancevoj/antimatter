package rip.antimatter.early;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** A description of the controls from the last real menu. Never load a mod on the startup thread. */
final class ButtonLayout {
    static final String EXTRA = "widget.";
    private static final int FORMAT = 1;
    private static int signature;
    private static boolean checked;
    final String screen;
    final int width, height;
    final List<Item> items = new ArrayList<>();

    ButtonLayout(String screen, int width, int height) {
        this.screen = screen;
        this.width = width;
        this.height = height;
    }

    static final class Item {
        final String type, label, key;
        final int id, x, y, w, h;
        final boolean active;
        final Glow.State light = new Glow.State();

        Item(int id, String type, String label, int x, int y, int w, int h, boolean active, String key) {
            this.id = id;
            this.type = type;
            this.label = label;
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
            this.active = active;
            this.key = key;
        }

        private double u = .5, v = .5;

        void pointer(double dx, double dy) {
            if (dx >= 0 && dx < w && dy >= 0 && dy < h) {
                u = dx / w;
                v = dy / h;
            }
        }

        int offsetX(int width) { return (int) (u * width); }
        int offsetY(int height) { return (int) (v * height); }

        String text() {
            return label.isEmpty() ? "..." : label;
        }
    }

    // Fingerprint the active jar list, including version-specific directories.
    // A renamed or updated jar invalidates both saved screens.
    private static synchronized int signature() throws IOException {
        if (checked) return signature;
        TreeSet<String> mods = new TreeSet<>();
        Path base = Instant.gameDir().resolve("mods");
        for (Path dir : Arrays.asList(base, base.resolve(Instant.VERSION))) {
            if (!Files.isDirectory(dir)) continue;
            try (DirectoryStream<Path> files = Files.newDirectoryStream(dir)) {
                for (Path p : files) {
                    String name = p.getFileName().toString().toLowerCase(Locale.ROOT);
                    if (!name.endsWith(".jar") && !name.endsWith(".zip")) continue;
                    mods.add(base.relativize(p) + ":" + Files.size(p) + ":" + Files.getLastModifiedTime(p).toMillis());
                }
            }
        }
        if (!mods.isEmpty()) {
            NavOptions opts = NavOptions.load(Instant.gameDir());
            signature = Objects.hash(mods, opts.get("lang", ""), opts.get("resourcePacks", "[]"));
        }
        checked = true;
        return signature;
    }

    private static Path file(boolean title) {
        return Instant.dir().resolve(title ? "title-buttons.bin" : "option-buttons.bin");
    }

    static void clear(boolean title) throws IOException {
        Files.deleteIfExists(file(title));
    }

    static ButtonLayout load(boolean title) {
        if (!Instant.forge()) return null;
        try {
            Path path = file(title);
            if (!Files.isRegularFile(path) || Files.size(path) > 131072) return null;
            try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(path)))) {
                int profile = signature();
                if (profile == 0 || in.readInt() != FORMAT || in.readInt() != profile) return null;
                ButtonLayout out = new ButtonLayout(in.readUTF(), in.readInt(), in.readInt());
                int count = in.readInt();
                if (count <= 0 || count > 128 || out.width <= 0 || out.height <= 0) return null;
                for (int i = 0; i < count; i++) {
                    Item b = new Item(in.readInt(), in.readUTF(), in.readUTF(), in.readInt(), in.readInt(),
                            in.readInt(), in.readInt(), in.readBoolean(), in.readUTF());
                    if (b.w < 1 || b.h < 1 || b.w > 8192 || b.h > 8192 || b.label.length() > 256) return null;
                    out.items.add(b);
                }
                return out;
            }
        } catch (IOException | RuntimeException unavailable) { return null; }
    }

    void save(boolean title) throws IOException {
        int profile = signature();
        if (profile == 0 || items.isEmpty() || items.size() > 128) return;
        Path path = file(title);
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(data)) {
            out.writeInt(FORMAT);
            out.writeInt(profile);
            out.writeUTF(screen);
            out.writeInt(width);
            out.writeInt(height);
            out.writeInt(items.size());
            for (Item b : items) {
                out.writeInt(b.id);
                out.writeUTF(b.type);
                out.writeUTF(b.label);
                out.writeInt(b.x);
                out.writeInt(b.y);
                out.writeInt(b.w);
                out.writeInt(b.h);
                out.writeBoolean(b.active);
                out.writeUTF(b.key);
            }
        }
        byte[] bytes = data.toByteArray();
        if (Files.isRegularFile(path) && Files.size(path) == bytes.length && Arrays.equals(bytes, Files.readAllBytes(path))) return;
        Files.createDirectories(path.getParent());
        Path temp = Files.createTempFile(path.getParent(), "widgets", ".tmp");
        try {
            Files.write(temp, bytes);
            try {
                Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    // Preserve short edge margins, otherwise follow the title grid or the window centre.
    private int left(Item b, int w) {
        if (b.x < 24) return b.x;
        if (width - b.x - b.w < 24) return w - (width - b.x);
        return w / 2 + b.x - width / 2;
    }

    private int top(Item b, int h, boolean title) {
        if (b.y < 24) return b.y;
        if (height - b.y - b.h < 24) return h - (height - b.y);
        int step = title ? 4 : 6;
        return h / step + b.y - height / step;
    }

    void pointer(int i, int w, int h, int mx, int my) {
        Item b = items.get(i);
        b.pointer(mx - left(b, w), my - top(b, h, true));
    }

    int hit(int w, int h, int mx, int my) {
        for (int i = 0; i < items.size(); i++) {
            Item b = items.get(i);
            int x = left(b, w), y = top(b, h, true);
            if (mx >= x && mx < x + b.w && my >= y && my < y + b.h) return b.active ? i : -1;
        }
        return -1;
    }

    void draw(NavGui g, int w, int h, int over, int queued, boolean theme) {
        for (int i = 0; i < items.size(); i++) {
            Item b = items.get(i);
            int x = left(b, w), y = top(b, h, true);
            boolean hover = over == i && b.active;
            String text = b.text();
            if ("language".equals(b.key)) {
                g.blitTex("textures/gui/widgets.png", x, y, 0, hover ? 126 : 106, 20, 20, 256, 256, -1);
            } else if (theme) Glow.button(g, b.light, x, y, b.w, b.h, text, b.active, hover);
            else {
                g.sprite(!b.active ? "widget/button_disabled" : hover ? "widget/button_highlighted" : "widget/button", x, y, b.w, b.h);
                if (g.width(text) > b.w - 4) text = "...";
                g.centered(text, x + b.w / 2, y + (b.h - 8) / 2, !b.active ? 0xffa0a0a0 : hover ? 0xffffffa0 : -1);
            }
            if (i == queued) Nav.queuedMarker(g, x, y, b.w, b.h);
        }
    }

    NavScreens options(int w, int h) {
        NavScreens page = new NavScreens();
        page.guiW = w;
        page.guiH = h;
        page.options.add(new NavScreens.Item(0, 15, w, 10, null, null, "label", true, 0, "options.title", ""));
        for (Item b : items) {
            page.options.add(new NavScreens.Item(left(b, w), top(b, h, false), b.w, b.h, null, null,
                    "button", b.active, 0, b.key, b.text()));
        }
        return page;
    }

    Item find(String key) {
        if (key != null) for (Item b : items) if (b.key.equals(key)) return b;
        return null;
    }
}
