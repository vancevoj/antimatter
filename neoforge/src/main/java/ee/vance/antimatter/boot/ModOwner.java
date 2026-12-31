package ee.vance.antimatter.boot;

import net.neoforged.fml.ModList;

import java.util.HashMap;
import java.util.Map;

/** Which mod a class belongs to, by package. Built lazily from the mod list. */
public final class ModOwner {
    private static volatile Map<String, String> byPackage;

    private ModOwner() {
    }

    public static String of(Class<?> c) {
        String n = c.getName();
        if (n.startsWith("net.minecraft.") || n.startsWith("com.mojang.")) {
            return "minecraft";
        }
        if (n.startsWith("net.neoforged.")) {
            return "neoforge";
        }
        int dot = n.lastIndexOf('.');
        String pkg = dot < 0 ? "" : n.substring(0, dot);
        Map<String, String> m = map();
        String id = m.get(pkg);
        return id == null ? "?" : id;
    }

    /**
     * Owner of a class by internal name: "minecraft", "neoforge", a mod id, or null for the JDK and libraries (classes in
     * no mod file).
     */
    public static String ofInternal(String internalName) {
        if (internalName.startsWith("net/minecraft/") || internalName.startsWith("com/mojang/")) {
            return "minecraft";
        }
        if (internalName.startsWith("net/neoforged/")) {
            return "neoforge";
        }
        if (internalName.startsWith("java/") || internalName.startsWith("javax/") || internalName.startsWith("jdk/") || internalName.startsWith("sun/")) {
            return null;
        }
        int slash = internalName.lastIndexOf('/');
        String pkg = slash < 0 ? "" : internalName.substring(0, slash).replace('/', '.');
        return map().get(pkg);
    }

    private static Map<String, String> map() {
        Map<String, String> m = byPackage;
        if (m != null) {
            return m;
        }
        Map<String, String> built = new HashMap<>();
        try {
            ModList list = ModList.get();
            if (list == null) {
                return built;
            }
            for (var file : list.getModFiles()) {
                try {
                    var packages = file.getFile().getSecureJar().moduleDataProvider().descriptor().packages();
                    String id = file.getMods().isEmpty() ? file.getFile().getFileName() : file.getMods().get(0).getModId();
                    for (String p : packages) {
                        built.putIfAbsent(p, id);
                    }
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
            return built;
        }
        byPackage = built;
        return built;
    }
}
