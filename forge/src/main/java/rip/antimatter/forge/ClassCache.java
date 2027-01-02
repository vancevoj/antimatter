package rip.antimatter.forge;

import rip.antimatter.core.*;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;

/** For the client classes with no Mixin target. First store the output, then
 * require the next transformation of identical inputs to agree before reuse. */
final class ClassCache {
    private final Path directory;
    private final AtomicInteger stored=new AtomicInteger(), checked=new AtomicInteger(), reused=new AtomicInteger();

    private ClassCache(Path directory) { this.directory=directory; }

    static ClassCache open() {
        if (!Feature.BOOT_CLASSCACHE.on()) return null;
        try {
            URL resource=Transformer.class.getResource("Transformer.class");
            URLConnection connection=resource.openConnection();
            if (!(connection instanceof JarURLConnection)) return null;
            URL ours=((JarURLConnection)connection).getJarFileURL();
            if (!ours.getProtocol().equals("file")) return null;
            MessageDigest md=MessageDigest.getInstance("SHA-256");
            try (InputStream stream=ours.openStream()) {
                byte[] data=new byte[65536];
                for (int n;(n=stream.read(data))>0;) md.update(data,0,n);
            }
            md.update(Config.patchKey().getBytes("UTF-8"));
            for (Feature feature:Feature.values()) md.update((byte)(feature.on()?1:0));
            Path root=Config.directory().toAbsolutePath().getParent().resolve("antimatter/classes");
            return new ClassCache(Files.createDirectories(root.resolve(id(md.digest()))));
        } catch (Exception unavailable) {
            Log.info("Using normal class transformations.");
            return null;
        }
    }

    private static String id(byte[] digest) {
        return new java.math.BigInteger(1,digest).toString(16);
    }

    final class Entry {
        final Path file;
        final byte[] key;
        byte[] earlier, ready;

        Entry(String name,byte[] input) throws Exception {
            MessageDigest md=MessageDigest.getInstance("SHA-256");
            md.update(name.getBytes("UTF-8"));
            key=md.digest(input);
            file=directory.resolve(id(key)+".bin");
            if (!Files.isRegularFile(file)) return;
            try (DataInputStream in=new DataInputStream(new BufferedInputStream(Files.newInputStream(file)))) {
                boolean proven=in.readBoolean();
                int size=in.readInt();
                if (size<0 || size>4194304) return;
                byte[] bytes=new byte[size], check=new byte[32];
                in.readFully(bytes);
                in.readFully(check);
                md.update(key);
                md.update((byte)(proven?1:0));
                if (!Arrays.equals(md.digest(bytes),check) || in.read()!=-1) return;
                if (proven) {
                    ready=bytes;
                    reused.incrementAndGet();
                } else earlier=bytes;
            } catch (IOException damaged) { /* Replace a truncated file after the normal pass. */ }
        }

        void remember(byte[] bytes) {
            if (bytes==null || bytes.length>4194304) return;
            try {
                boolean proven=earlier!=null;
                if (proven && !Arrays.equals(earlier,bytes)) {
                    Files.deleteIfExists(file);
                    return;
                }
                Path temp=Files.createTempFile(directory,"building",".tmp");
                try {
                    MessageDigest md=MessageDigest.getInstance("SHA-256");
                    md.update(key);
                    md.update((byte)(proven?1:0));
                    try (DataOutputStream out=new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(temp)))) {
                        out.writeBoolean(proven); out.writeInt(bytes.length); out.write(bytes); out.write(md.digest(bytes));
                    }
                    Files.move(temp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
                    (proven?checked:stored).incrementAndGet();
                } finally { Files.deleteIfExists(temp); }
            } catch (Exception unavailable) { /* Keep the normal output. */ }
        }
    }

    Entry lookup(String name,byte[] input) {
        if (!Feature.BOOT_CLASSCACHE.on()) return null;
        try { return new Entry(name,input); }
        catch (Exception unavailable) { return null; }
    }
    void report() {
        Log.info("Client classes: "+stored+" stored, "+checked+" verified, "+reused+" reused");
    }
}
