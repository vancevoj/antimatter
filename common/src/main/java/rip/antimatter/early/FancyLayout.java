package rip.antimatter.early;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A FancyMenu layout file ({@code config/fancymenu/customization/*.txt}), read as plain data: a {@code type = ...} line,
 * then blocks of {@code key = value} lines ({@code name { ... }}). The format was read from real pack files; nothing
 * here runs or links FancyMenu.
 */
public final class FancyLayout {
    /** One {@code name { ... }} block. Keys keep their file order. */
    public static final class Block {
        public final String type;
        public final Map<String, String> p = new LinkedHashMap<>();

        Block(String type) {
            this.type = type;
        }

        public String get(String k) {
            return p.get(k);
        }

        public String get(String k, String def) {
            String v = p.get(k);
            return v == null ? def : v;
        }

        public int i(String k, int def) {
            String v = p.get(k);
            if (v == null) {
                return def;
            }
            try {
                return Integer.parseInt(v.trim());
            } catch (NumberFormatException e) {
                try {
                    return (int) Double.parseDouble(v.trim());
                } catch (NumberFormatException e2) {
                    return def;
                }
            }
        }

        public double d(String k, double def) {
            String v = p.get(k);
            if (v == null) {
                return def;
            }
            try {
                return Double.parseDouble(v.trim());
            } catch (NumberFormatException e) {
                return def;
            }
        }

        public boolean b(String k, boolean def) {
            String v = p.get(k);
            return v == null ? def : v.trim().equalsIgnoreCase("true");
        }

        /** Keys of the form {@code [prefix:id]...}; used for executable blocks and loading requirements. */
        public String bracket(String prefix) {
            for (Map.Entry<String, String> e : p.entrySet()) {
                if (e.getKey().startsWith(prefix)) {
                    return e.getKey() + "=" + e.getValue();
                }
            }
            return null;
        }
    }

    public final Path file;
    public final String type;
    public final Block meta;
    public final List<Block> blocks;

    private FancyLayout(Path file, String type, Block meta, List<Block> blocks) {
        this.file = file;
        this.type = type;
        this.meta = meta;
        this.blocks = blocks;
    }

    public String identifier() {
        return meta == null ? "" : meta.get("identifier", "");
    }

    public boolean enabled() {
        return meta != null && meta.b("is_enabled", true);
    }

    public List<Block> all(String blockType) {
        List<Block> out = new ArrayList<>();
        for (Block b : blocks) {
            if (b.type.equals(blockType)) {
                out.add(b);
            }
        }
        return out;
    }

    /** Parses one file; null when it is not a layout. */
    public static FancyLayout parse(Path file, String text) {
        String type = null;
        Block meta = null;
        List<Block> blocks = new ArrayList<>();
        Block cur = null;
        for (String raw : text.split("\r?\n")) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("##")) {
                continue;
            }
            if (cur == null) {
                if (line.endsWith("{")) {
                    cur = new Block(line.substring(0, line.length() - 1).trim());
                } else {
                    int eq = line.indexOf('=');
                    if (eq > 0 && line.substring(0, eq).trim().equals("type")) {
                        type = line.substring(eq + 1).trim();
                    }
                }
                continue;
            }
            if (line.equals("}")) {
                if (cur.type.equals("layout-meta")) {
                    meta = cur;
                } else {
                    blocks.add(cur);
                }
                cur = null;
                continue;
            }
            int eq = line.indexOf('=');
            if (eq > 0) {
                cur.p.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
            }
        }
        if (type == null) {
            return null;
        }
        return new FancyLayout(file, type, meta, blocks);
    }

    /** Every enabled layout in {@code customization/} for one screen identifier (or class name), in FancyMenu's index order. */
    public static List<FancyLayout> forScreen(Path fancymenuDir, String... identifiers) {
        List<FancyLayout> out = new ArrayList<>();
        Path dir = fancymenuDir.resolve("customization");
        if (!Files.isDirectory(dir)) {
            return out;
        }
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "*.txt")) {
            for (Path f : ds) {
                try {
                    FancyLayout l = parse(f, new String(Files.readAllBytes(f), StandardCharsets.UTF_8));
                    if (l == null || !"fancymenu_layout".equals(l.type) || !l.enabled()) {
                        continue;
                    }
                    for (String id : identifiers) {
                        if (id.equalsIgnoreCase(l.identifier())) {
                            out.add(l);
                            break;
                        }
                    }
                } catch (IOException | RuntimeException e) {
                    Instant.log("FancyMenu layout not readable, skipped: " + f.getFileName() + " (" + e + ")");
                }
            }
        } catch (IOException e) {
            return out;
        }
        out.sort(Comparator.comparingInt((FancyLayout l) -> l.meta.i("layout_index", 0)).thenComparing(l -> l.file.getFileName().toString()));
        return out;
    }

    /** True when the block's own loading requirement container is empty ({@code [groups:][instances:]}) or absent. */
    public static boolean requirementsEmpty(Block b, String idKey) {
        String id = b.get(idKey);
        if (id == null || id.isEmpty()) {
            return true;
        }
        String v = b.get("[loading_requirement_container_meta:" + id + "]");
        return v == null || emptyRequirement(v);
    }

    static boolean emptyRequirement(String v) {
        String s = v.replace(" ", "");
        return s.isEmpty() || s.equals("[groups:][instances:]");
    }
}
