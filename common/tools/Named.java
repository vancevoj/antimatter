import net.fabricmc.tinyremapper.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/**
 * Build tool: Named NAMES.tiny MCPDIR MINECRAFT.jar OUT.jar: the game with readable names, to compile against and to read.
 * Mojang's scrambler drops which class sits inside which; that comes back from the community's list, and parameters get their names.
 */
public final class Named {
    public static void main(String[] a) throws Exception {
        Path tmp = Paths.get(a[3].replace(".jar", "-part.jar"));
        Files.deleteIfExists(tmp);
        TinyRemapper r = TinyRemapper.newRemapper().withMappings(TinyUtils.createTinyMappingProvider(Paths.get(a[0]), "obf", "mcp")).ignoreConflicts(true).build();
        try (OutputConsumerPath out = new OutputConsumerPath.Builder(tmp).build()) {
            r.readInputs(Paths.get(a[2]));
            r.apply(out);
        } finally {
            r.finish();
        }
        Path mcp = Paths.get(a[1]);
        Map<String, Object> inner = object(new Json(new String(Files.readAllBytes(mcp.resolve("exceptor.json")), "UTF-8")).value());
        Map<String, String> params = new HashMap<>(), srg = new HashMap<>(), ctor = new HashMap<>();
        for (String l : Files.readAllLines(mcp.resolve("params.csv"))) { String[] p = l.split(",", 3); params.put(p[0], p[1]); }
        String[] now = {""};
        for (String l : Files.readAllLines(Paths.get(a[0]))) {
            String[] p = l.split("\t");
            if (p[0].equals("c")) now[0] = p[3];
            else if (p.length > 4 && p[1].equals("m")) srg.put(now[0] + "." + p[5] + p[2], p[4]);
        }
        for (String l : Files.readAllLines(mcp.resolve("joined.exc"))) { int i = l.indexOf(".<init>"); if (i > 0 && l.contains("|p_i")) ctor.put(l.substring(0, i) + l.substring(i + 7, l.indexOf('=')), l.substring(l.indexOf("|p_i") + 1).split("_")[1]); }
        Map<String, String> obf = new HashMap<>();
        for (String l : Files.readAllLines(Paths.get(a[0]))) { String[] p = l.split("\t"); if (p[0].equals("c")) obf.put(p[3], p[1]); }
        Path done = Paths.get(a[3]);
        int nested = 0;
        try (ZipFile z = new ZipFile(tmp.toFile()); ZipOutputStream o = new ZipOutputStream(Files.newOutputStream(done))) {
            for (ZipEntry e : Collections.list(z.entries())) {
                if (e.isDirectory() || !e.getName().endsWith(".class")) continue;
                byte[] b = z.getInputStream(e).readAllBytes();
                ClassNode c = new ClassNode();
                new ClassReader(b).accept(c, 0);
                Object i = inner.get(c.name);
                if (i != null && c.innerClasses.isEmpty()) { // what Forge changed has them
                    Map<String, Object> m = object(i);
                    if (m.get("innerClasses") != null) for (Object x : (List<?>) m.get("innerClasses")) { Map<String, Object> n = object(x); c.innerClasses.add(new InnerClassNode((String) n.get("inner_class"), (String) n.get("outer_class"), (String) n.get("inner_name"), n.get("access") == null ? 0 : Integer.parseInt((String) n.get("access"), 16))); nested++; }
                    // Some older maps give a static member enum an owner-only EnclosingMethod
                    // as well as an InnerClasses entry. javac treats that pair as a local class.
                    boolean member = c.innerClasses.stream().anyMatch(n -> c.name.equals(n.name)
                            && n.outerName != null && n.innerName != null);
                    if (!member && m.get("enclosingMethod") != null) { Map<String, Object> n = object(m.get("enclosingMethod")); c.outerClass = (String) n.get("owner"); c.outerMethod = (String) n.get("name"); c.outerMethodDesc = (String) n.get("desc"); }
                }
                for (MethodNode m : c.methods) {
                    String id = m.name.equals("<init>") ? ctor.get(c.name + m.desc) : null;
                    if (id == null) { String s = srg.get(c.name + "." + m.name + scramble(m.desc, obf)); if (s != null && s.startsWith("func_")) id = s.split("_")[1]; }
                    m.localVariables = null;
                    m.visibleParameterAnnotations = m.invisibleParameterAnnotations = null; // counted differently for inner classes, which javac takes for a damaged file
                    if (id == null || (m.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0) continue;
                    LabelNode s = new LabelNode(), t = new LabelNode();
                    m.instructions.insert(s); m.instructions.add(t);
                    m.localVariables = new ArrayList<>();
                    int at = 0;
                    Set<String> used = new HashSet<>();
                    if ((m.access & Opcodes.ACC_STATIC) == 0) { m.localVariables.add(new LocalVariableNode("this", "L" + c.name + ";", null, s, t, at++)); }
                    for (Type p : Type.getArgumentTypes(m.desc)) { String n = params.getOrDefault("p_" + id + "_" + at + "_", "p" + at); if (!used.add(n)) n += at; m.localVariables.add(new LocalVariableNode(n, p.getDescriptor(), null, s, t, at)); at += p.getSize(); }
                }
                ClassWriter w = new ClassWriter(0);
                c.accept(w);
                ZipEntry n = new ZipEntry(e.getName()); n.setTime(315550800000L);
                o.putNextEntry(n); o.write(w.toByteArray()); o.closeEntry();
            }
        }
        Files.delete(tmp);
        System.out.println("named game: " + inner.size() + " classes with nesting, " + nested + " entries");
    }

    private static String scramble(String desc, Map<String, String> obf) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < desc.length(); i++) {
            char c = desc.charAt(i);
            b.append(c);
            if (c != 'L') continue;
            int e = desc.indexOf(';', i);
            String n = desc.substring(i + 1, e);
            b.append(obf.getOrDefault(n, n)).append(';');
            i = e;
        }
        return b.toString();
    }

    @SuppressWarnings("unchecked") private static Map<String, Object> object(Object o) { return (Map<String, Object>) o; }

    private static final class Json {
        private final String s; private int i;
        Json(String s) { this.s = s; }
        private char next() { while (Character.isWhitespace(s.charAt(i))) i++; return s.charAt(i); }
        Object value() {
            char c = next();
            if (c == '{') { Map<String, Object> m = new HashMap<>(); i++; while (next() != '}') { String k = text(); next(); i++; m.put(k, value()); if (next() == ',') i++; } i++; return m; }
            if (c == '[') { List<Object> l = new ArrayList<>(); i++; while (next() != ']') { l.add(value()); if (next() == ',') i++; } i++; return l; }
            if (c == '"') return text();
            int st = i; while (",}] \n\r\t".indexOf(s.charAt(i)) < 0) i++; return s.substring(st, i);
        }
        private String text() { next(); int e = s.indexOf('"', i + 1); String t = s.substring(i + 1, e); i = e + 1; return t; }
    }
}
