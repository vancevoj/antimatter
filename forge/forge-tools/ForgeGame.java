import net.minecraftforge.fml.repackage.com.nothome.delta.GDiffPatcher;

import java.io.*;
import java.util.*;
import java.util.jar.*;
import java.util.zip.*;

/**
 * Build tool (Java 8, with Forge's universal jar and its lzma library on the class path): ForgeGame UNIVERSAL.jar MINECRAFT.jar OUT.jar :
 * Minecraft's scrambled classes as Forge changes them while it starts.
 */
public final class ForgeGame {
    static byte[] bytes(InputStream in) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] b = new byte[65536];
        for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
        return o.toByteArray();
    }

    public static void main(String[] a) throws Exception {
        ZipFile universal = new ZipFile(a[0]), game = new ZipFile(a[1]);
        ByteArrayOutputStream unpacked = new ByteArrayOutputStream();
        JarOutputStream jo = new JarOutputStream(unpacked);
        Pack200.newUnpacker().unpack(new LZMA.LzmaInputStream(universal.getInputStream(universal.getEntry("binpatches.pack.lzma"))), jo);
        jo.close();
        Map<String, List<byte[]>> patches = new HashMap<String, List<byte[]>>();
        JarInputStream ji = new JarInputStream(new ByteArrayInputStream(unpacked.toByteArray()));
        for (JarEntry e; (e = ji.getNextJarEntry()) != null; ) {
            if (!e.getName().startsWith("binpatch/client/") || !e.getName().endsWith(".binpatch")) continue;
            DataInputStream d = new DataInputStream(new ByteArrayInputStream(bytes(ji)));
            d.readUTF();
            String source = d.readUTF();
            d.readUTF();
            if (d.readBoolean()) d.readInt();
            byte[] p = new byte[d.readInt()];
            d.readFully(p);
            if (!patches.containsKey(source)) patches.put(source, new ArrayList<byte[]>());
            patches.get(source).add(p);
        }
        ZipOutputStream o = new ZipOutputStream(new FileOutputStream(a[2]));
        int n = 0;
        for (ZipEntry e : Collections.list(game.entries())) {
            if (!e.getName().endsWith(".class")) continue;
            String name = e.getName().substring(0, e.getName().length() - 6).replace('/', '.');
            byte[] b = bytes(game.getInputStream(e));
            List<byte[]> l = patches.remove(name);
            if (l != null) for (byte[] p : l) { b = new GDiffPatcher().patch(b, p); n++; }
            o.putNextEntry(new ZipEntry(e.getName()));
            o.write(b);
            o.closeEntry();
        }
        for (Map.Entry<String, List<byte[]>> x : patches.entrySet()) { // classes only Forge has
            o.putNextEntry(new ZipEntry(x.getKey().replace('.', '/') + ".class"));
            o.write(new GDiffPatcher().patch(new byte[0], x.getValue().get(0)));
            o.closeEntry();
            n++;
        }
        o.close();
        System.out.println(n + " classes changed by Forge");
    }
}
