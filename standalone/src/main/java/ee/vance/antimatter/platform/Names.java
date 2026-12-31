package ee.vance.antimatter.platform;

/**
 * Names of Minecraft's classes and members as the running game has them. NeoForge and the edition without a mod loader
 * run with Mojang's names, so this one hands back what it gets. Fabric's game before 26.1 has names of its own; its
 * copy of this class looks them up.
 */
public final class Names {
    private Names() {
    }

    /** Whether {@code running} is the running game's name for a member that Mojang calls {@code mojang}. */
    public static boolean is(String owner, String running, String mojang) {
        return running.equals(mojang);
    }

    /** Another mod's patch class with the members' names as Mojang calls them, so that every check here can read it. */
    public static org.objectweb.asm.tree.ClassNode readable(String patch, org.objectweb.asm.tree.ClassNode node) {
        return node;
    }
}
