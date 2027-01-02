package rip.antimatter.bench;

import rip.antimatter.probe.Forensics;
import rip.antimatter.early.VersionLine;
import java.util.*;

/** Only the ids, versions and package names given by the loader. No archive or class scanning. */
public final class Edition {
    static final Map<String, String> versions = new TreeMap<>();
    static final Map<String, String> titles = new TreeMap<>();
    private static boolean ready;
    private static volatile boolean standard=true;
    public static boolean standard() { return standard; }
    static boolean forge;

    private Edition() {}
    public static synchronized String environment() {
        identify();
        return versions.toString();
    }
    public static synchronized void register(String id, String name, String version, Set<String> packages) {
        if (id == null || !id.matches("[a-zA-Z][a-zA-Z0-9_.-]{0,99}")) return;
        if (!id.equals("minecraft") && !id.equals("mcp") && !id.equals("FML") && !id.equalsIgnoreCase("forge")
                && !id.equals("antimatter") && !id.equals("antimatter_shaders")) standard=false;
        forge = true;
        versions.put(id, version);
        titles.put(id, name);
        Forensics.registerMod(id, packages);
    }
    public static synchronized void identify() {
        if (ready) return;
        ready = true;
        versions.put("antimatter", "0.6.5");
        versions.put("minecraft", "1.12.2");
        if (VersionLine.ADDON.contains("0.5.3")) versions.put("antimatter_shaders", "0.5.3");
        Forensics.registerMod("antimatter", Collections.singleton("rip.antimatter"));
        Forensics.registerMod("antimatter_shaders", Collections.singleton("rip.antimatter.shaders"));
    }
}
