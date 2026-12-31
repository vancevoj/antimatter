package ee.vance.antimatter.boot.stage;

/** Stitched textures kept between starts: off by default where it exists, and not on this version. */
public final class AtlasCache {
    private AtlasCache() {
    }

    public static String report() { return "Texture atlases are stitched at every start"; }
}
