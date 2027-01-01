package rip.antimatter.boot;

/** Which mod a class belongs to: Minecraft or Antimatter. */
public final class ModOwner {
    private ModOwner() { }
    public static String of(Class<?> c) { return ofInternal(c.getName().replace('.', '/')); }
    public static String ofInternal(String name) { return name.matches("rip/antimatter/(?!shaders/).*") ? "antimatter" : "minecraft"; }
}
