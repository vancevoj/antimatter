package net.neoforged.neoforgespi.language;

public interface IModInfo {
    String getModId();
    String getDisplayName();
    Object getVersion();
    IModFileInfo getOwningFile();
}
