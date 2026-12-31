package ee.vance.antimatter.platform;

/**
 * Names of Minecraft's classes and members that our code and our lists keep as text. The build writes the loader's names
 * (loader/tool/Strings), and every such text is asked for here when it is used. This loader's game always has those names.
 */
public final class Here {
    private Here() {
    }

    public static String names(String text) {
        return text;
    }
}
