package ee.vance.antimatter.install;

import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.Charset;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

/**
 * Java can keep the classes a program needs in one file, already read and checked, and map it at the next start
 * (class data sharing). Mojang's Java comes without any such file, so Minecraft reads some 25,000 classes from its jars
 * before the title is there. This makes the file for exactly this game: this jar, these libraries, this Java, this memory
 * manager. When one of them changes, Java does not use the file and starts as before (plain/Archive then has a new one made).
 * The installer runs this, and the game itself in a process of its own after it has closed.
 */
public final class ClassArchive {
    /** Recorded from a running game: the classes from the start to the title and a while of playing. */
    static final String LIST = "/antimatter-classes.txt";
    /**
     * What the launcher has to tell Java besides the file: no word about a file that is missing or does not fit any more, a damaged one is noticed
     * instead of believed (without that Java would crash at every start), and the file lies in memory where it was made for, which saves the time the check takes.
     */
    static final List<String> WITH = Collections.unmodifiableList(Arrays.asList("-XX:+IgnoreUnrecognizedVMOptions", "-XX:+UnlockDiagnosticVMOptions", "-XX:+VerifySharedSpaces", "-XX:ArchiveRelocationMode=0", "-Xlog:cds=off", "-Xlog:aot=off"));
    /** In the game jar and in the list: when this one comes out of the file, the game's classes do. */
    private static final String PROOF = "ee.vance.antimatter.plain.Archive";
    private static final long ROOM = 600_000_000L;
    private static final Charset UTF8 = Charset.forName("UTF-8");

    private ClassArchive() {
    }

    /** Whether this edition uses one: it has a list of classes. */
    static boolean known() { return ClassArchive.class.getResource(LIST) != null && !"false".equals(System.getProperty("antimatter.quickStart")); }

    /** The flags for the launcher's file. The place may be relative to the folder the game runs in. */
    static List<String> flags(String file) {
        List<String> out = new ArrayList<String>(WITH);
        out.add("-XX:SharedArchiveFile=" + file);
        return out;
    }

    /**
     * Starts Java once to write the file, with the class path and the flags the game has, and once more to see whether it is taken.
     * @param classPath in the game's order
     * @param work      where the file and everything made on the way go
     * @return null, or what went wrong
     */
    static String make(Path java, List<String> flags, List<Path> classPath, Path out, Path work) throws IOException, InterruptedException {
        Files.createDirectories(work);
        Path part = work.resolve("classes.part"), list = work.resolve("classes.txt"), log = work.resolve("classes.log"), check = work.resolve("classes-check.log"), links = null;
        try (FileChannel only = FileChannel.open(work.resolve("classes.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE); FileLock mine = only.tryLock()) {
            if (mine == null) return "somebody else is making it";
            if (Files.getFileStore(work).getUsableSpace() < ROOM) return "the disk is nearly full";
            for (Path p : classPath) if (!Files.isRegularFile(p)) return "not there: " + p;
            try (InputStream in = ClassArchive.class.getResourceAsStream(LIST)) {
                if (in == null) return "no class list";
                Files.copy(in, list, StandardCopyOption.REPLACE_EXISTING);
            }
            try {
                StringBuilder same = new StringBuilder();
                for (String f : flags) if (counts(f)) same.append(quoted(f)).append('\n');
                Path in = work;
                List<Path> from = classPath;
                if (File.separatorChar == '\\' && !ascii(classPath)) {
                    in = links = links(work, from = new ArrayList<Path>(classPath));
                    if (links == null) return "no place for a folder with a plain name";
                }
                String way = "-XX:SharedArchiveFile=\"classes.part\"\n";
                if (links != null) Files.copy(list, links.resolve("classes.txt"));
                int r = run(java, in, log, "-Xshare:dump\n-Xmx512M\n-XX:SharedClassListFile=classes.txt\n" + way + same + path(from));
                if (links != null && Files.isRegularFile(links.resolve("classes.part"))) Files.move(links.resolve("classes.part"), part, StandardCopyOption.REPLACE_EXISTING);
                if (r != 0 || !Files.isRegularFile(part)) return "Java ended with " + r + ", see " + log;
                // -Xshare:on: Java refuses to start when it cannot use the file
                r = run(java, work, check, "-Xshare:on\n-Xmx256M\n-XX:+UnlockDiagnosticVMOptions\n-XX:+VerifySharedSpaces\n-Xlog:class+load\n" + way + same + path(classPath) + PROOF + "\n");
                if (r != 0) return "Java does not take it (" + r + "), see " + check;
                if (!new String(Files.readAllBytes(check), "ISO-8859-1").contains(PROOF + " source: shared objects file")) return "the game's classes are not in it, see " + log;
                // On the disk before it gets its name: after a power cut there is either a whole file or none.
                try (FileChannel c = FileChannel.open(part, StandardOpenOption.WRITE)) { c.force(true); }
                Files.move(part, out, StandardCopyOption.REPLACE_EXISTING);
                Files.deleteIfExists(check);
                return null;
            } finally {
                for (Path p : new Path[]{part, list, work.resolve("classes.args")}) Files.deleteIfExists(p);
                if (links != null) clear(links);
            }
        }
    }

    private static boolean ascii(List<Path> paths) {
        for (Path p : paths) for (char c : p.toString().toCharArray()) if (c > 126) return false;
        return true;
    }

    /**
     * Windows: Java compares where a class came from with the class path in two different encodings and leaves out every class below a folder with
     * letters outside ASCII (a player's name). What the common folder of the class path is called does not count later. So it is made
     * from a folder with a plain name whose files are second names (hard links) of the real ones: same place below the folder, same size, same time.
     * A link to the whole folder would not do, Java looks through it.
     */
    private static Path links(Path work, List<Path> paths) {
        Path top = paths.get(0).getParent();
        for (Path p : paths) while (top != null && !p.startsWith(top)) top = top.getParent();
        for (String place : new String[]{"ProgramData", "PUBLIC", "SystemDrive"}) {
            String env = System.getenv(place);
            if (top == null || env == null) continue;
            Path to = Paths.get(env.endsWith(":") ? env + "\\" : env, "antimatter-" + Integer.toHexString(work.toString().hashCode()));
            if (!ascii(Collections.singletonList(to))) continue;
            clear(to); // left over from a time the PC was switched off
            try {
                Files.createDirectory(to);
                List<Path> out = new ArrayList<Path>();
                for (Path p : paths) {
                    Path l = to.resolve(top.relativize(p).toString());
                    Files.createDirectories(l.getParent());
                    try {
                        Files.createLink(l, p);
                    } catch (IOException | UnsupportedOperationException otherDrive) {
                        Files.copy(p, l, StandardCopyOption.COPY_ATTRIBUTES);
                    }
                    out.add(l);
                }
                if (!ascii(out)) throw new IOException("a file's own name");
                paths.clear();
                paths.addAll(out);
                return to;
            } catch (IOException notHere) {
                clear(to);
            }
        }
        return null;
    }

    /** Only for the folder made above: no folder in it is a link, and deleting the second name of a file leaves the file. */
    private static void clear(Path folder) {
        if (Files.isDirectory(folder, LinkOption.NOFOLLOW_LINKS)) {
            try (DirectoryStream<Path> all = Files.newDirectoryStream(folder)) {
                for (Path p : all) if (Files.isSymbolicLink(p)) Files.deleteIfExists(p); else clear(p);
            } catch (IOException | DirectoryIteratorException unreadable) {
                return;
            }
        }
        try {
            Files.deleteIfExists(folder);
        } catch (IOException inUse) {
            // the next time
        }
    }

    private static String path(List<Path> classPath) {
        StringBuilder s = new StringBuilder();
        for (Path p : classPath) s.append(s.length() == 0 ? "" : File.pathSeparator).append(p);
        return "-cp\n" + quoted(s.toString()) + "\n";
    }

    private static int run(Path java, Path in, Path log, String text) throws IOException, InterruptedException {
        Path args = in.resolve("classes.args");
        Files.write(args, text.getBytes(Charset.forName(System.getProperty("sun.jnu.encoding", "UTF-8")))); // what java reads its command line in
        ProcessBuilder b = new ProcessBuilder(java.toString(), "@classes.args").directory(in.toFile()).redirectErrorStream(true).redirectOutput(log.toFile());
        b.environment().keySet().removeAll(Arrays.asList("JAVA_TOOL_OPTIONS", "_JAVA_OPTIONS", "JDK_JAVA_OPTIONS"));
        Process p = b.start();
        p.getOutputStream().close();
        try {
            if (p.waitFor(10, TimeUnit.MINUTES)) return p.exitValue();
            return -1;
        } finally {
            if (p.isAlive()) p.destroyForcibly().waitFor(10, TimeUnit.SECONDS); // while it writes the file Java does not listen to a polite request
        }
    }

    /** Flags that decide how classes lie in memory have to be the same as in the game; sizes and the rest do not matter. */
    static boolean counts(String f) {
        return f.matches("-XX:[+-]Use\\w*GC") || f.contains("CompactObjectHeaders") || f.contains("UseCompressed") || f.contains("ObjectAlignment") || f.contains("UnlockExperimental") || f.contains("AOTClassLinking")
                || f.startsWith("--add-exports=") || f.startsWith("--add-opens=") || f.startsWith("--enable-native-access=");
    }

    private static String quoted(String s) { return '"' + s.replace("\\", "\\\\") + '"'; }

    /**
     * From plain/Archive, in a process of its own that runs in the folder with the file. "classes.ask" there says what to do, one thing a line: the name of the
     * file, then "path FILE" and "flag FLAG" in the game's order. "classes.made" says "done" or what went wrong.
     */
    public static void main(String[] none) throws Exception {
        Path work = Paths.get("").toAbsolutePath(), java = Paths.get(System.getProperty("java.home"), "bin", File.separatorChar == '\\' ? "java.exe" : "java");
        List<String> flags = new ArrayList<String>();
        List<Path> path = new ArrayList<Path>();
        String wrong;
        try {
            List<String> ask = Files.readAllLines(work.resolve("classes.ask"), UTF8);
            for (String l : ask.subList(1, ask.size())) if (l.startsWith("path ")) path.add(Paths.get(l.substring(5))); else flags.add(l.substring(5));
            wrong = make(java, flags, path, work.resolve(ask.get(0)), work);
        } catch (Exception e) {
            wrong = e.toString();
        }
        Files.deleteIfExists(work.resolve("classes.ask"));
        Files.write(work.resolve("classes.made"), (wrong == null ? "done" : wrong).getBytes(UTF8));
        System.exit(wrong == null ? 0 : 1);
    }
}
