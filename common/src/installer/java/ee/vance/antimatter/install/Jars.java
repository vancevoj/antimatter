package ee.vance.antimatter.install;

import java.io.*;
import java.nio.file.Path;
import java.util.*;
import java.util.zip.*;

/** Reads jars into memory: classes by internal name, everything else by path. */
final class Jars {
    private Jars() {
    }

    static void read(Path jar, Map<String, byte[]> classes, Map<String, byte[]> files) throws IOException {
        ZipFile z = new ZipFile(jar.toFile());
        try {
            for (ZipEntry e : Collections.list(z.entries())) {
                String n = e.getName();
                if (e.isDirectory() || n.endsWith("MANIFEST.MF") || n.endsWith(".SF") || n.endsWith(".RSA") || n.endsWith(".DSA")) continue; // Mojang's signature does not fit a changed jar
                if (n.endsWith(".class")) classes.put(n.substring(0, n.length() - 6), bytes(z.getInputStream(e)));
                else if (!files.containsKey(n)) files.put(n, bytes(z.getInputStream(e)));
            }
        } finally {
            z.close();
        }
    }

    static byte[] bytes(InputStream in) throws IOException {
        try {
            ByteArrayOutputStream o = new ByteArrayOutputStream(Math.max(8192, in.available()));
            byte[] b = new byte[65536];
            for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
            return o.toByteArray();
        } finally {
            in.close();
        }
    }
}
