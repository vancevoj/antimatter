package net.neoforged.fml;

import net.neoforged.neoforgespi.language.IModFileInfo;
import net.neoforged.neoforgespi.language.IModInfo;
import net.neoforged.neoforgespi.locating.IModFile;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Without a mod loader: Minecraft, Antimatter and, when installed, Antimatter Shaders. */
public final class ModList {
    private record Info(String getModId, String getDisplayName, Object getVersion, IModFileInfo getOwningFile) implements IModInfo { }
    private static final class File implements IModFileInfo, IModFile {
        final Path path; List<IModInfo> mods;
        File(Path path) { this.path = path; }
        public List<IModInfo> getMods() { return mods; }
        public IModFile getFile() { return this; }
        public Path getFilePath() { return path; }
        public String getFileName() { return path == null ? "" : String.valueOf(path.getFileName()); }
    }
    private static final ModList ONE = new ModList();
    private final Map<String, IModFileInfo> files = new LinkedHashMap<>();

    private ModList() {
        for (var m : ee.vance.antimatter.plain.Plain.mods()) {
            File f = new File(m.path());
            f.mods = List.of(new Info(m.id(), m.name(), m.version(), f));
            files.put(m.id(), f);
        }
    }
    public static ModList get() { return ONE; }
    public IModFileInfo file(String id) { return files.get(id); }
    public List<IModFileInfo> getModFiles() { return List.copyOf(files.values()); }
    public List<IModInfo> getMods() { return files.values().stream().flatMap(f -> f.getMods().stream()).toList(); }
    public boolean isLoaded(String id) { return files.containsKey(id); }
    public int size() { return files.size(); }
    public Optional<ModContainer> getModContainerById(String id) { return Optional.ofNullable(files.get(id)).map(f -> new ModContainer(f.getMods().get(0))); }
}
