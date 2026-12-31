package net.neoforged.fml.loading;

public final class LoadingModList {
    private static final LoadingModList ONE = new LoadingModList();
    public static LoadingModList get() { return ONE; }
    public net.neoforged.neoforgespi.language.IModFileInfo getModFileById(String id) { return net.neoforged.fml.ModList.get().file(id); }
    public java.util.List<net.neoforged.neoforgespi.language.IModFileInfo> getModFiles() { return net.neoforged.fml.ModList.get().getModFiles(); }
    public java.util.List<net.neoforged.neoforgespi.language.IModInfo> getMods() { return net.neoforged.fml.ModList.get().getMods(); }
}
