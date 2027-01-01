package net.neoforged.fml.loading;

public final class FMLLoader {
    public record VersionInfo(String neoForgeVersion, String fmlVersion, String mcVersion, String neoFormVersion) {
        public String mcAndNeoFormVersion() { return mcVersion + "-" + neoFormVersion; }
    }
    private static final VersionInfo INFO = new VersionInfo("none", "none", rip.antimatter.plain.Plain.MINECRAFT, "none");
    public static VersionInfo versionInfo() { return INFO; }
    public static net.neoforged.api.distmarker.Dist getDist() { return rip.antimatter.plain.Plain.DIST; }
    public static LoadingModList getLoadingModList() { return LoadingModList.get(); }
    private FMLLoader() { }
}
