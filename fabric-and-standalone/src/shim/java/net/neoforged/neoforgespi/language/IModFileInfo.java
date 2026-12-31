package net.neoforged.neoforgespi.language;

public interface IModFileInfo {
    java.util.List<IModInfo> getMods();
    net.neoforged.neoforgespi.locating.IModFile getFile();
    default String versionString() { return String.valueOf(getMods().get(0).getVersion()); }
}
