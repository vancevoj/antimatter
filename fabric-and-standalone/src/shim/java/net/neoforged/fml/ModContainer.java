package net.neoforged.fml;

public record ModContainer(net.neoforged.neoforgespi.language.IModInfo info) {
    public net.neoforged.neoforgespi.language.IModInfo getModInfo() { return info; }
    public String getModId() { return info.getModId(); }
}
