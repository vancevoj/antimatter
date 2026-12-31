package ee.vance.antimatter.early;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.Manifest;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Finds mods in mods/ that change the title screen or the loading screen, before any mod has loaded, so the early
 * window never shows a vanilla-style title in a pack whose real one looks different. A mod counts when
 * it is a known menu mod (FancyMenu, Drippy Loading Screen, Custom Main Menu...) or has a mixin into
 * {@code TitleScreen} or {@code LoadingOverlay} (read from its mixin configs and the classes' {@code @Mixin}
 * annotations), nested jars included. The answer is kept in .antimatter/instant/menu-mods.txt keyed by the listing of
 * mods/ (names, sizes, times), so later launches only list the folder.
 */
final class MenuMods {
    private static final Set<String> KNOWN = Set.of("fancymenu", "drippyloadingscreen", "custommainmenu", "custom_main_menu",
            "mainmenu", "custommenu", "titlescreen", "loadingscreens", "mainmenucredits", "minecraft_title_screen",
            "custom-splash-screen", "customsplashscreen", "panoramica");
    private static final Set<String> TARGETS = Set.of("net/minecraft/client/gui/screens/TitleScreen",
            "net/minecraft/client/gui/screens/LoadingOverlay");
    private static final Pattern MOD_ID = Pattern.compile("modId\\s*=\\s*\"([^\"]+)\"");
    private static final Pattern NAME = Pattern.compile("displayName\\s*=\\s*\"([^\"]+)\"");
    private static final Pattern MIXIN_CFG = Pattern.compile("config\\s*=\\s*\"([^\"]+)\"");

    private MenuMods() {
    }

    /** The first mod that changes the title or loading screen, as "Name (why)", or null. */
    static String detect(Path mods, Path cacheDir) {
        StringBuilder key = new StringBuilder();
        List<Path> jars = new ArrayList<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(mods, "*.jar")) {
            for (Path p : ds) {
                jars.add(p);
            }
        } catch (IOException e) {
            return null;
        }
        jars.sort(null);
        for (Path p : jars) {
            try {
                key.append(p.getFileName()).append(' ').append(Files.size(p)).append(' ').append(Files.getLastModifiedTime(p).toMillis()).append('\n');
            } catch (IOException ignored) {
                key.append(p.getFileName()).append('\n');
            }
        }
        String k = Integer.toHexString(key.toString().hashCode()) + "-" + jars.size();
        Path cache = cacheDir.resolve("menu-mods.txt");
        try {
            if (Files.isRegularFile(cache)) {
                List<String> l = Files.readAllLines(cache, StandardCharsets.UTF_8);
                if (!l.isEmpty() && l.get(0).equals(k)) {
                    return l.size() > 1 && !l.get(1).isEmpty() ? l.get(1) : null;
                }
            }
        } catch (IOException ignored) {
            // scan again
        }
        // Every jar, a few at a time (plain Java threads, nothing native): menu mods first in the answer.
        List<String> hits = java.util.Collections.synchronizedList(new ArrayList<>());
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(
                Math.max(2, Math.min(8, Runtime.getRuntime().availableProcessors() / 2)), r -> {
                    Thread t = new Thread(r, "antimatter-menu-scan");
                    t.setDaemon(true);
                    return t;
                });
        try {
            List<java.util.concurrent.Future<?>> fs = new ArrayList<>();
            for (Path p : jars) {
                fs.add(pool.submit(() -> {
                    try (java.util.zip.ZipFile zf = new java.util.zip.ZipFile(p.toFile())) {
                        String f = scan(zf);
                        if (f != null) {
                            hits.add(f);
                        }
                    } catch (Throwable ignored) {
                        // an unreadable jar is the game's problem, not ours
                    }
                }));
            }
            for (java.util.concurrent.Future<?> f : fs) {
                try {
                    f.get();
                } catch (Exception ignored) {
                    // counted as nothing found in that jar
                }
            }
        } finally {
            pool.shutdown();
        }
        List<String> sorted = new ArrayList<>(hits);
        sorted.sort((a, b) -> Boolean.compare(!a.endsWith("(menu mod)"), !b.endsWith("(menu mod)")) != 0
                ? Boolean.compare(!a.endsWith("(menu mod)"), !b.endsWith("(menu mod)")) : a.compareTo(b));
        String found = sorted.isEmpty() ? null : String.join(", ", sorted.subList(0, Math.min(3, sorted.size())))
                + (sorted.size() > 3 ? " and " + (sorted.size() - 3) + " more" : "");
        try {
            Files.createDirectories(cacheDir);
            Files.writeString(cache, k + "\n" + (found == null ? "" : found) + "\n", StandardCharsets.UTF_8);
        } catch (IOException ignored) {
            // scanned again next launch
        }
        return found;
    }

    private static boolean wanted(String n) {
        return n.equals("META-INF/neoforge.mods.toml") || n.equals("META-INF/mods.toml") || n.equals("META-INF/MANIFEST.MF")
                || (n.endsWith(".json") && (!n.contains("/") || n.contains("mixin")))
                || (n.endsWith(".class") && n.toLowerCase(java.util.Locale.ROOT).contains("mixin"));
    }

    /** A jar on disk: only the entries that matter are read (the central directory gives their places). */
    static String scan(java.util.zip.ZipFile zf) throws IOException {
        Map<String, byte[]> entries = new HashMap<>();
        List<byte[]> nested = new ArrayList<>();
        for (var en = zf.entries(); en.hasMoreElements(); ) {
            ZipEntry e = en.nextElement();
            String n = e.getName();
            if (wanted(n) || (n.startsWith("META-INF/jarjar/") && n.endsWith(".jar"))) {
                try (InputStream in = zf.getInputStream(e)) {
                    if (n.endsWith(".jar")) {
                        nested.add(in.readAllBytes());
                    } else {
                        entries.put(n, in.readAllBytes());
                    }
                }
            }
        }
        return check(entries, nested, 0);
    }

    /** A nested jar (its bytes). */
    static String scan(byte[] jar, int depth) throws IOException {
        Map<String, byte[]> entries = new HashMap<>();
        List<byte[]> nested = new ArrayList<>();
        try (ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(jar))) {
            for (ZipEntry e; (e = z.getNextEntry()) != null; ) {
                String n = e.getName();
                if (wanted(n)) {
                    entries.put(n, z.readAllBytes());
                } else if (depth < 2 && n.startsWith("META-INF/jarjar/") && n.endsWith(".jar")) {
                    nested.add(z.readAllBytes());
                }
            }
        }
        return check(entries, nested, depth);
    }

    private static String check(Map<String, byte[]> entries, List<byte[]> nested, int depth) throws IOException {
        String toml = text(entries.get("META-INF/neoforge.mods.toml"));
        if (toml == null) {
            toml = text(entries.get("META-INF/mods.toml"));
        }
        String name = null;
        List<String> configs = new ArrayList<>();
        if (toml != null) {
            Matcher m = MOD_ID.matcher(toml);
            while (m.find()) {
                String id = m.group(1);
                if (id.equals("antimatter")) {
                    return null;
                }
                if (KNOWN.contains(id.toLowerCase(java.util.Locale.ROOT))) {
                    Matcher dn = NAME.matcher(toml);
                    return (dn.find() ? dn.group(1) : id) + " (menu mod)";
                }
            }
            Matcher dn = NAME.matcher(toml);
            name = dn.find() ? dn.group(1) : null;
            Matcher mc = MIXIN_CFG.matcher(toml);
            while (mc.find()) {
                configs.add(mc.group(1));
            }
        }
        byte[] mf = entries.get("META-INF/MANIFEST.MF");
        if (mf != null) {
            String cfgs = new Manifest(new ByteArrayInputStream(mf)).getMainAttributes().getValue("MixinConfigs");
            if (cfgs != null) {
                for (String c : cfgs.split(",")) {
                    configs.add(c.trim());
                }
            }
        }
        for (String c : configs) {
            String json = text(entries.get(c));
            if (json == null) {
                continue;
            }
            JsonObject o;
            try {
                o = JsonParser.parseString(json).getAsJsonObject();
            } catch (RuntimeException e) {
                continue;
            }
            String pkg = o.has("package") ? o.get("package").getAsString() : "";
            for (String list : new String[]{"mixins", "client"}) {
                if (!o.has(list) || !o.get(list).isJsonArray()) {
                    continue;
                }
                for (JsonElement el : (JsonArray) o.get(list)) {
                    String cls = (pkg.isEmpty() ? "" : pkg + ".") + el.getAsString();
                    byte[] b = entries.get(cls.replace('.', '/') + ".class");
                    String target = b == null ? null : target(b);
                    if (target != null) {
                        String who = name != null ? name : c;
                        return who + " (mixin " + cls.substring(cls.lastIndexOf('.') + 1) + " into " + target.substring(target.lastIndexOf('/') + 1) + ")";
                    }
                }
            }
        }
        for (byte[] n : nested) {
            if (depth >= 2) {
                break;
            }
            String f = scan(n, depth + 1);
            if (f != null) {
                return f;
            }
        }
        return null;
    }

    /** The title or loading screen class a mixin targets, or null. */
    static String target(byte[] cls) {
        String[] hit = new String[1];
        new ClassReader(cls).accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            public AnnotationVisitor visitAnnotation(String desc, boolean visible) {
                if (!desc.equals("Lorg/spongepowered/asm/mixin/Mixin;")) {
                    return null;
                }
                return new AnnotationVisitor(Opcodes.ASM9) {
                    @Override
                    public AnnotationVisitor visitArray(String name) {
                        return new AnnotationVisitor(Opcodes.ASM9) {
                            @Override
                            public void visit(String n, Object value) {
                                String t = value instanceof Type ty ? ty.getInternalName() : value instanceof String s ? s.replace('.', '/') : null;
                                if (t != null && TARGETS.contains(t)) {
                                    hit[0] = t;
                                }
                            }
                        };
                    }
                };
            }
        }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return hit[0];
    }

    private static String text(byte[] b) {
        return b == null ? null : new String(b, StandardCharsets.UTF_8);
    }
}
