package antimatter.build;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/** A jar that is being written. A name that is there already is not taken again, and all files have the same time, so the same source gives the same jar. */
final class Jar implements AutoCloseable {
    // Avoid the ZIP epoch sentinel. Java would also store a timestamp in the builder's local time zone.
    private static final LocalDateTime TIME = LocalDateTime.of(1980, 1, 1, 0, 0, 2);
    private final ZipOutputStream out;
    private final Set<String> names = new HashSet<>();

    Jar(Path file) {
        try {
            out = new ZipOutputStream(Files.newOutputStream(file));
            out.setLevel(9);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    Jar put(String name, byte[] data) {
        if (!names.add(name)) return this;
        try {
            ZipEntry e = new ZipEntry(name);
            e.setTimeLocal(TIME);
            out.putNextEntry(e);
            out.write(data);
            out.closeEntry();
            return this;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    Jar put(String name, String text) {
        return put(name, text.getBytes(StandardCharsets.UTF_8));
    }

    /** All files of a folder, except those with one name. */
    Jar folder(Path folder, String without) {
        for (Path f : Tools.files(folder, n -> !n.equals(without))) put(Tools.name(folder, f), Tools.bytes(f));
        return this;
    }

    Jar folder(Path folder) {
        return folder(folder, "");
    }

    @Override
    public void close() {
        try {
            out.close();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // ---- jars that are there

    /** The names in a jar, without folders, as they stand in it. */
    static List<String> names(Path jar) {
        try (ZipFile z = new ZipFile(jar.toFile())) {
            List<String> names = new ArrayList<>();
            z.stream().filter(e -> !e.isDirectory()).forEach(e -> names.add(e.getName()));
            return names;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static void each(Path jar, Predicate<String> which, BiConsumer<String, byte[]> to) {
        try (ZipFile z = new ZipFile(jar.toFile())) {
            for (ZipEntry e : z.stream().filter(e -> !e.isDirectory() && which.test(e.getName()))
                    .sorted(java.util.Comparator.comparing(ZipEntry::getName)).toList()) {
                try (InputStream in = z.getInputStream(e)) {
                    to.accept(e.getName(), in.readAllBytes());
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** One file out of a jar, null: it is not there. */
    static byte[] read(Path jar, String name) {
        byte[][] found = new byte[1][];
        each(jar, name::equals, (n, data) -> found[0] = data);
        return found[0];
    }
}
