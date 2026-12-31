package net.neoforged.fml.loading;

public enum FMLPaths {
    GAMEDIR(""), CONFIGDIR("config"), MODSDIR("mods");
    private final String sub;
    FMLPaths(String sub) { this.sub = sub; }
    public java.nio.file.Path get() {
        java.nio.file.Path p = ee.vance.antimatter.plain.Plain.gameDir();
        return sub.isEmpty() ? p : p.resolve(sub);
    }
}
