package ee.vance.antimatter.plain.ext;

/** Small additions to Minecraft's own class, the same answers a game without other mods always gives. */
public interface ExtCamera {
    default float getRoll() { return 0.0F; }
}
