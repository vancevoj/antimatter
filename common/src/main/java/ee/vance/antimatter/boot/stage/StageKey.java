package ee.vance.antimatter.boot.stage;

import net.minecraft.server.packs.CompositePackResources;
import net.minecraft.server.packs.FilePackResources;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PathPackResources;
import net.minecraft.server.packs.VanillaPackResources;
import net.minecraft.server.packs.resources.ResourceManager;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.fml.loading.FMLPaths;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.stream.Stream;

/**
 * The inputs of a resource reload stage that are known before it runs: every file under the mods folder, every launch
 * class path entry, game, loader and Antimatter versions, and the resource manager's packs in their order (each pack's
 * type and id, plus the files behind it: a zip's size and time, every file under a folder pack). Packs of another
 * type (generated in memory by a mod) cannot be fingerprinted; they are counted, and the background check covers them.
 */
public final class StageKey {
    private static final Map<ResourceManager, StageKey> KEYS = new WeakHashMap<>();
    /** NeoForge's empty container pack and Fabric API's placeholder (Connector): no resources, only pack metadata. */
    private static final java.util.Set<String> EMPTY = java.util.Set.of("net.neoforged.neoforge.resource.EmptyPackResources",
            "net.fabricmc.fabric.impl.resource.loader.PlaceholderResourcePack");
    private static volatile String base;
    private static final ThreadLocal<StringBuilder> DUMP = new ThreadLocal<>();

    public final String hex;
    public final List<String> opaque;

    private StageKey(String hex, List<String> opaque) {
        this.hex = hex;
        this.opaque = opaque;
    }

    public static StageKey of(ResourceManager rm) throws Exception {
        synchronized (KEYS) {
            StageKey k = KEYS.get(rm);
            if (k == null) {
                k = compute(rm);
                KEYS.put(rm, k);
            }
            return k;
        }
    }

    /** Mods, class path and versions only (the part a refusal is tied to). */
    public static String base() throws Exception {
        String b = base;
        if (b == null) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            put(md, "stage base 1");
            put(md, System.getProperty("java.vm.version"));
            try {
                var v = FMLLoader.versionInfo();
                put(md, v.mcVersion() + " " + v.neoForgeVersion() + " " + v.fmlVersion());
            } catch (Throwable t) {
                put(md, "versions?");
            }
            try {
                put(md, ModList.get().getModContainerById("antimatter").map(c -> c.getModInfo().getVersion().toString()).orElse("?"));
            } catch (Throwable t) {
                put(md, "antimatter?");
            }
            Path mods = FMLPaths.MODSDIR.get();
            if (Files.isDirectory(mods)) {
                walk(md, mods);
            }
            for (String prop : new String[] {"java.class.path", "jdk.module.path", "legacyClassPath"}) {
                String v = System.getProperty(prop);
                if (v == null) {
                    continue;
                }
                for (String e : v.split(File.pathSeparator)) {
                    if (e.isBlank()) {
                        continue;
                    }
                    Path p = Path.of(e);
                    if (Files.isDirectory(p)) {
                        walk(md, p); // development: the mod's own classes and resources
                    } else {
                        file(md, e, p);
                    }
                }
            }
            b = HexFormat.of().formatHex(md.digest());
            base = b;
        }
        return b;
    }

    private static StageKey compute(ResourceManager rm) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        put(md, base());
        List<String> opaque = new ArrayList<>();
        try (Stream<PackResources> packs = rm.listPacks()) {
            for (PackResources p : (Iterable<PackResources>) packs::iterator) {
                pack(md, p, opaque);
            }
        }
        String hex = HexFormat.of().formatHex(md.digest());
        StringBuilder d = DUMP.get();
        return new StageKey(hex, List.copyOf(opaque));
    }

    private static void pack(MessageDigest md, PackResources p, List<String> opaque) throws Exception {
        put(md, p.getClass().getName());
        put(md, p.packId());
        if (p instanceof CompositePackResources) {
            put(md, "composite");
            Object primary = field(p, CompositePackResources.class, "primaryPackResources");
            Object stack = field(p, CompositePackResources.class, "packResourcesStack");
            pack(md, (PackResources) primary, opaque);
            for (Object o : (List<?>) stack) {
                pack(md, (PackResources) o, opaque);
            }
        } else if (p instanceof FilePackResources) {
            Object access = field(p, FilePackResources.class, "zipFileAccess");
            File f = (File) field(access, access.getClass(), "file");
            file(md, "zip", f.toPath());
        } else if (p instanceof PathPackResources) {
            Path root = (Path) field(p, PathPackResources.class, "root");
            if (root.getFileSystem() == FileSystems.getDefault()) {
                walk(md, root);
            } else {
                // A folder inside a jar: the jar itself is in base() (mods folder or class path). FML's union file
                // system numbers each jar it opens in a URI ("x.jar#348!/"), in an order that changes per launch.
                put(md, root.toUri().toString().replaceAll("(%23|#)\\d+", ""));
            }
        } else if (p instanceof VanillaPackResources) {
            put(md, "vanilla"); // the game jar is in base()
        } else if (EMPTY.contains(p.getClass().getName())) {
            put(md, "empty"); // packs that by their code hold no resources (only their own metadata)
        } else {
            opaque.add(p.packId() + " (" + p.getClass().getName() + ")");
        }
    }

    private static Object field(Object o, Class<?> owner, String name) throws Exception {
        Field f = owner.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(o);
    }

    private static void walk(MessageDigest md, Path dir) throws IOException {
        try (Stream<Path> s = Files.walk(dir)) {
            List<Path> files = s.filter(Files::isRegularFile).sorted().toList();
            put(md, dir.toString());
            for (Path p : files) {
                file(md, dir.relativize(p).toString(), p);
            }
        }
    }

    private static void file(MessageDigest md, String label, Path p) {
        put(md, label);
        try {
            BasicFileAttributes a = Files.readAttributes(p, BasicFileAttributes.class);
            put(md, a.size() + " " + a.lastModifiedTime().toMillis());
        } catch (IOException e) {
            put(md, "missing");
        }
    }

    static void put(MessageDigest md, String s) {
        StringBuilder d = DUMP.get();
        if (d != null) {
            d.append(s).append('\n');
        }
        md.update(s.getBytes(StandardCharsets.UTF_8));
        md.update((byte) 0);
    }
}
