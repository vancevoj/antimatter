package ee.vance.antimatter.plain.ext;

/** Small additions to Minecraft's own class, the same answers a game without other mods always gives. */
public interface ExtQuad {
    default boolean hasAmbientOcclusion() { return true; }
}
