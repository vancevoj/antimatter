package ee.vance.antimatter.plain.ext;

/** Small additions to Minecraft's own class, the same answers a game without other mods always gives. */
public interface ExtLevel {
    /** Parts of other mods' multipart entities. The dragon's parts never collide in Minecraft itself. */
    default java.util.Collection<net.neoforged.neoforge.entity.PartEntity<?>> antimatter$getPartEntities() { return java.util.List.of(); }
}
