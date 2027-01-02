package rip.antimatter.boot;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Which mod a class belongs to: the one whose jar has it. Fabric keeps no list of packages, so it is looked up once per package. */
public final class ModOwner {
    private static final Map<String, String> BY_PACKAGE = new ConcurrentHashMap<>();

    private ModOwner() {
    }

    public static String of(Class<?> c) {
        String owner = ofInternal(c.getName().replace('.', '/'));
        return owner == null ? "?" : owner;
    }

    /** "minecraft", "antimatter", a mod id, or null for the JDK, the loader and libraries. A lambda counts as the class it is in. */
    public static String ofInternal(String name) {
        if (name.startsWith("net/minecraft/") || name.startsWith("com/mojang/")) {
            return "minecraft";
        }
        if (name.matches("rip/antimatter/(?!shaders/).*")) {
            return "antimatter";
        }
        int slash = file(name).lastIndexOf('/');
        String id = BY_PACKAGE.computeIfAbsent(slash < 0 ? "" : name.substring(0, slash), p -> find(file(name)));
        return id.isEmpty() ? null : id;
    }

    /** The class that has a file: without the name Java gives to a lambda made in it. */
    static String file(String name) {
        int lambda = name.indexOf("$$Lambda");
        return lambda < 0 ? name : name.substring(0, lambda);
    }

    private static String find(String name) {
        for (ModContainer mod : FabricLoader.getInstance().getAllMods()) {
            if (!mod.getMetadata().getType().equals("builtin") && mod.findPath(name + ".class").isPresent()) {
                return mod.getMetadata().getId();
            }
        }
        return "";
    }
}
