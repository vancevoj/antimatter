package ee.vance.antimatter.install;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

final class Jars {
    private Jars() {
    }

    /** Classes by internal name. */
    static Map<String, byte[]> classes(Path jar) throws IOException {
        Map<String, byte[]> out = new LinkedHashMap<>(16384);
        read(jar, out, new LinkedHashMap<>());
        return out;
    }

    /** Leaves out the folders and the signature, which cannot match a changed jar. */
    static void read(Path jar, Map<String, byte[]> classes, Map<String, byte[]> files) throws IOException {
        try (ZipFile z = new ZipFile(jar.toFile())) {
            for (var it = z.entries(); it.hasMoreElements(); ) {
                ZipEntry e = it.nextElement();
                String n = e.getName();
                if (e.isDirectory() || n.startsWith("META-INF/") && (n.endsWith(".SF") || n.endsWith(".RSA") || n.endsWith(".MF"))) continue;
                try (InputStream in = z.getInputStream(e)) {
                    if (n.endsWith(".class")) classes.putIfAbsent(n.substring(0, n.length() - 6), in.readAllBytes());
                    else files.putIfAbsent(n, in.readAllBytes());
                }
            }
        }
    }
}
