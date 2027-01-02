package rip.antimatter.bench;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.UUID;

/** The world of the benchmark. Only a folder this class has made, with the word it has put in it, is ever deleted. */
final class TrialWorld {
    private static final String MARKER = ".antimatter-benchmark", NAME = "Antimatter-Benchmark-[0-9a-f-]{36}";
    final String id;
    final String word;
    private final Path folder;

    private TrialWorld(Path saves, String id, String word) {
        this.id = id;
        this.word = word;
        folder = saves.resolve(id);
    }

    static TrialWorld make(Path saves) throws IOException {
        Files.createDirectories(saves);
        TrialWorld w = new TrialWorld(saves.toRealPath(), "Antimatter-Benchmark-" + UUID.randomUUID(), UUID.randomUUID().toString());
        Files.createDirectory(w.folder);
        Files.write(w.folder.resolve(MARKER), w.word.getBytes(java.nio.charset.StandardCharsets.UTF_8), StandardOpenOption.CREATE_NEW);
        return w;
    }

    /** One that an earlier game has left behind. Null: that is not what the notes say it is. */
    static TrialWorld found(Path saves, String id, String word) {
        if (id == null || word == null || !id.matches(NAME)) return null;
        try {
            TrialWorld w = new TrialWorld(saves.toRealPath(), id, word);
            return w.ours() ? w : null;
        } catch (IOException e) {
            return null;
        }
    }

    private boolean ours() throws IOException {
        Path m = folder.resolve(MARKER);
        return Files.isDirectory(folder, LinkOption.NOFOLLOW_LINKS) && Files.isRegularFile(m, LinkOption.NOFOLLOW_LINKS) && Files.size(m) == word.length() && new String(Files.readAllBytes(m), java.nio.charset.StandardCharsets.UTF_8).equals(word);
    }

    /** The game must have closed it. True when nothing of it is left. */
    boolean remove() {
        try {
            if (Files.notExists(folder, LinkOption.NOFOLLOW_LINKS)) return true;
            if (!ours()) return false;
            Path marker = folder.resolve(MARKER);
            Files.walkFileTree(folder, new SimpleFileVisitor<Path>() {   // links are not followed
                @Override
                public FileVisitResult visitFile(Path f, BasicFileAttributes a) throws IOException {
                    if (!f.equals(marker)) Files.delete(f);   // last of all: what is left after a failure can still be recognised
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path d, IOException e) throws IOException {
                    if (e != null) throw e;
                    if (d.equals(folder)) Files.delete(marker);
                    Files.delete(d);
                    return FileVisitResult.CONTINUE;
                }
            });
            return Files.notExists(folder, LinkOption.NOFOLLOW_LINKS);
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }
}
