package ee.vance.antimatter.install;

import org.objectweb.asm.*;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.MethodRemapper;
import org.objectweb.asm.commons.Remapper;

import java.util.*;
import java.util.stream.IntStream;

/**
 * Gives the classes of Mojang's client jar their real names, with the name list Mojang publishes for every version.
 * Runs on the player's PC with files that come from Mojang; neither the names nor the renamed game are ever shipped.
 */
public final class Rename {
    /** One class of the list: real name, members by scrambled name (methods with their scrambled description). */
    private static final class Names {
        final String first;
        String name;
        final Map<String, String> fields = new HashMap<>(), methods = new HashMap<>();
        Names(String name) { this.first = this.name = name; }
    }

    private final Map<String, Names> classes = new HashMap<>(16384);
    private final Map<String, String[]> parents = new HashMap<>(16384);

    /** Library class to helper, for the game's classes that are swapped, and the scrambled names of those. */
    private final Map<String, String> helpers = new HashMap<>();
    private final Set<String> gone = new HashSet<>();

    /** Lines of the version's own table that rename members, applied once the class hierarchy is known. */
    private final List<String[]> members = new ArrayList<>();

    public Rename(List<String> list) { this(list, List.of()); }

    /**
     * @param list Mojang's list (ProGuard format: real name first)
     * @param own  what Antimatter calls by another name than this version does, so one source fits several versions:
     *             {@code class old new} (inner classes follow), {@code method owner name desc new} (owner by its old name, desc * = every shape,
     *             classes below the owner follow), {@code field owner name new}, and {@code swap old library helper}: the game's class goes,
     *             everything that used it uses the library's class, and what was called on it is a static method of the helper
     *             (the object first; {@code make} for a constructor; a field is read and written by a method of its name)
     */
    public Rename(List<String> list, List<String> own) {
        Map<String, String> scrambled = new HashMap<>(16384);
        for (String l : list) {
            if (l.isEmpty() || l.charAt(0) == '#' || l.charAt(0) == ' ') continue;
            int arrow = l.indexOf(" -> ");
            scrambled.put(l.substring(0, arrow), l.substring(arrow + 4, l.length() - 1).replace('.', '/'));
        }
        Names now = null;
        for (String l : list) {
            if (l.isEmpty() || l.stripLeading().startsWith("#")) continue;
            int arrow = l.indexOf(" -> ");
            if (l.charAt(0) != ' ') {
                String real = l.substring(0, arrow);
                now = new Names(real.replace('.', '/'));
                classes.put(scrambled.get(real), now);
                continue;
            }
            String left = l.substring(4, arrow), to = l.substring(arrow + 4);
            int space = left.indexOf(' '), paren = left.indexOf('(');
            if (paren < 0) {
                now.fields.put(to, left.substring(space + 1));
            } else {
                String type = left.substring(left.lastIndexOf(':', space) + 1, space);
                StringBuilder d = new StringBuilder("(");
                String args = left.substring(paren + 1, left.indexOf(')'));
                if (!args.isEmpty()) for (String s : args.split(",")) d.append(descriptor(s, scrambled));
                now.methods.put(to + d.append(')').append(descriptor(type, scrambled)), left.substring(space + 1, paren));
            }
        }
        Map<String, String> moved = new HashMap<>();
        for (String l : own) {
            if (l.isBlank() || l.startsWith("#")) continue;
            String[] p = l.strip().split("\\s+");
            if (p[0].equals("class")) moved.put(p[1], p[2]);
            else if (p[0].equals("swap")) {
                moved.put(p[1], p[2]);
                helpers.put(p[2], p[3]);
                gone.add(p[1]);
            } else members.add(p);
        }
        if (moved.isEmpty()) return;
        Set<String> swapped = Set.copyOf(gone);
        gone.clear();
        classes.forEach((scrambledName, n) -> { if (swapped.contains(n.first)) gone.add(scrambledName); });
        Set<String> used = new HashSet<>();
        for (Names n : classes.values()) {
            for (String c = n.name; ; c = c.substring(0, c.lastIndexOf('$'))) {
                String to = moved.get(c);
                if (to != null) {
                    n.name = to + n.name.substring(c.length());
                    used.add(c);
                    break;
                }
                if (c.lastIndexOf('$') < 0) break;
            }
        }
        if (used.size() < moved.size()) throw new IllegalArgumentException("not in this Minecraft: " + moved.keySet().stream().filter(c -> !used.contains(c)).toList());
    }

    /** The table's renamed members, in the named class and everything below it. */
    private void renameMembers() {
        Map<String, List<String>> below = new HashMap<>();
        parents.forEach((c, up) -> { for (String u : up) below.computeIfAbsent(u, k -> new ArrayList<>()).add(c); });
        Map<String, String> byName = new HashMap<>();
        classes.forEach((scrambled, n) -> byName.put(n.first, scrambled));
        List<String> wrong = new ArrayList<>();
        for (String[] m : members) {
            boolean method = m[0].equals("method");
            if (!method && !m[0].equals("field")) throw new IllegalArgumentException(String.join(" ", m));
            String start = byName.get(m[1]), desc = method ? m[3] : null, to = m[m.length - 1];
            int hits = 0;
            Deque<String> look = new ArrayDeque<>(start == null ? List.of() : List.of(start));
            Set<String> seen = new HashSet<>();
            while (!look.isEmpty()) {
                String c = look.poll();
                if (!seen.add(c)) continue;
                if (method) look.addAll(below.getOrDefault(c, List.of()));
                Names n = classes.get(c);
                if (n == null) continue;
                for (var e : (method ? n.methods : n.fields).entrySet()) {
                    if (!e.getValue().equals(m[2])) continue;
                    if (method && !desc.equals("*") && !map.mapMethodDesc(e.getKey().substring(e.getKey().indexOf('('))).equals(desc)) continue;
                    e.setValue(to);
                    hits++;
                }
            }
            if (hits == 0) wrong.add((start == null ? "no such class: " : "nothing to rename: ") + String.join(" ", m));
        }
        if (!wrong.isEmpty()) throw new IllegalArgumentException(String.join("\n", wrong));
    }

    private static String descriptor(String type, Map<String, String> scrambled) {
        int arrays = 0;
        while (type.endsWith("[]")) {
            type = type.substring(0, type.length() - 2);
            arrays++;
        }
        String d = switch (type) {
            case "void" -> "V";
            case "boolean" -> "Z";
            case "byte" -> "B";
            case "char" -> "C";
            case "short" -> "S";
            case "int" -> "I";
            case "long" -> "J";
            case "float" -> "F";
            case "double" -> "D";
            default -> "L" + scrambled.getOrDefault(type, type).replace('.', '/') + ";";
        };
        return "[".repeat(arrays) + d;
    }

    /** Whether this jar still has Mojang's scrambled names (26.1 and later come with real ones). */
    public static boolean needed(Set<String> classNames) {
        return !classNames.contains("net/minecraft/client/Minecraft");
    }

    private final Remapper map = new Remapper() {
        @Override public String map(String c) {
            Names n = classes.get(c);
            return n == null ? null : n.name;
        }

        @Override public String mapFieldName(String owner, String name, String desc) { return find(owner, name, false, name); }
        @Override public String mapRecordComponentName(String owner, String name, String desc) { return find(owner, name, false, name); }
        @Override public String mapMethodName(String owner, String name, String desc) {
            return name.charAt(0) == '<' ? name : find(owner, name + desc, true, name);
        }
    };

    /** The class itself, then everything it inherits from. */
    private String find(String owner, String key, boolean method, String otherwise) {
        Deque<String> look = new ArrayDeque<>();
        look.add(owner);
        while (!look.isEmpty()) {
            String c = look.poll();
            Names n = classes.get(c);
            if (n == null) continue;
            String r = (method ? n.methods : n.fields).get(key);
            if (r != null) return r;
            String[] up = parents.get(c);
            if (up != null) look.addAll(Arrays.asList(up));
        }
        return otherwise;
    }

    public Map<String, byte[]> apply(Map<String, byte[]> game) {
        game.forEach((name, b) -> {
            ClassReader r = new ClassReader(b);
            String[] up = Arrays.copyOf(r.getInterfaces(), r.getInterfaces().length + 1);
            up[up.length - 1] = r.getSuperName();
            parents.put(name, up);
        });
        renameMembers();
        List<Map.Entry<String, byte[]>> in = game.entrySet().stream().filter(e -> !gone.contains(e.getKey())).toList();
        byte[][] out = new byte[in.size()][];
        IntStream.range(0, out.length).parallel().forEach(i -> out[i] = one(in.get(i).getValue()));
        Map<String, byte[]> named = new LinkedHashMap<>(in.size() * 2);
        for (int i = 0; i < out.length; i++) named.put(map.mapType(in.get(i).getKey()), out[i]);
        return named;
    }

    private byte[] one(byte[] b) {
        ClassReader r = new ClassReader(b);
        ClassWriter w = new ClassWriter(0);
        r.accept(new ClassRemapper(w, map) {
            /** A class the table moved into or out of another one: its entry follows, or goes when it stands alone now. */
            @Override public void visitInnerClass(String name, String outer, String inner, int access) {
                String n = map.mapType(name), o = outer == null ? null : map.mapType(outer);
                if (outer == null || n.startsWith(o + "$")) { super.visitInnerClass(name, outer, inner, access); return; }
                int cut = n.lastIndexOf('$');
                if (cut > 0) cv.visitInnerClass(n, n.substring(0, cut), n.substring(cut + 1), access);
            }

            @Override protected MethodVisitor createMethodRemapper(MethodVisitor plain) {
                MethodVisitor mv = helpers.isEmpty() ? plain : swap(plain);
                return new MethodRemapper(api, mv, remapper) {
                    @Override public void visitInvokeDynamicInsn(String name, String desc, Handle boot, Object... args) {
                        if (boot.getOwner().equals("java/lang/invoke/LambdaMetafactory")) {
                            // The method a lambda stands for belongs to the interface the call returns.
                            Object[] a = args.clone();
                            for (int i = 0; i < a.length; i++) a[i] = remapper.mapValue(a[i]);
                            mv.visitInvokeDynamicInsn(remapper.mapMethodName(Type.getReturnType(desc).getInternalName(), name, ((Type) args[0]).getDescriptor()),
                                    remapper.mapMethodDesc(desc), (Handle) remapper.mapValue(boot), a);
                            return;
                        }
                        super.visitInvokeDynamicInsn(name, desc, boot, args);
                    }
                };
            }
        }, 0);
        return w.toByteArray();
    }

    /** After {@link #apply}: "c scrambled name", then its "f scrambled desc name" and "m scrambled desc name" (descriptors scrambled too). */
    private List<String> names() {
        List<String> out = new ArrayList<>();
        new TreeMap<>(classes).forEach((c, n) -> {
            out.add("c " + c + " " + n.name);
            n.fields.forEach((k, v) -> out.add("f " + k + " " + v));
            n.methods.forEach((k, v) -> out.add("m " + k.substring(0, k.indexOf('(')) + " " + k.substring(k.indexOf('(')) + " " + v));
        });
        return out;
    }

    /** What was called on a swapped class goes to its helper. */
    private MethodVisitor swap(MethodVisitor to) {
        return new MethodVisitor(Opcodes.ASM9, to) {
            private boolean made;

            @Override public void visitMethodInsn(int op, String owner, String name, String desc, boolean itf) {
                String helper = helpers.get(owner);
                if (helper == null) { super.visitMethodInsn(op, owner, name, desc, itf); return; }
                if (name.equals("<init>")) {   // the two references to the object that was not made yet are still below the arguments
                    super.visitMethodInsn(Opcodes.INVOKESTATIC, helper, "make", desc.substring(0, desc.length() - 1) + "L" + owner + ";", false);
                    super.visitInsn(Opcodes.DUP_X2);
                    super.visitInsn(Opcodes.POP);
                    super.visitInsn(Opcodes.POP2);
                    made = true;
                    return;
                }
                super.visitMethodInsn(Opcodes.INVOKESTATIC, helper, name, op == Opcodes.INVOKESTATIC ? desc : "(L" + owner + ";" + desc.substring(1), false);
            }

            @Override public void visitFieldInsn(int op, String owner, String name, String desc) {
                String helper = helpers.get(owner);
                if (helper == null) super.visitFieldInsn(op, owner, name, desc);
                else if (op == Opcodes.GETSTATIC) super.visitFieldInsn(op, helper, name, desc);
                else super.visitMethodInsn(Opcodes.INVOKESTATIC, helper, name, op == Opcodes.GETFIELD ? "(L" + owner + ";)" + desc : "(L" + owner + ";" + desc + ")V", false);
            }

            @Override public void visitInvokeDynamicInsn(String name, String desc, Handle boot, Object... args) {
                Object[] a = args.clone();
                for (int i = 0; i < a.length; i++) if (a[i] instanceof Handle h && helpers.containsKey(h.getOwner())) {
                    String helper = helpers.get(h.getOwner()), self = "L" + h.getOwner() + ";", d = h.getDesc();
                    a[i] = switch (h.getTag()) {
                        case Opcodes.H_INVOKESTATIC -> new Handle(Opcodes.H_INVOKESTATIC, helper, h.getName(), d, false);
                        case Opcodes.H_NEWINVOKESPECIAL -> new Handle(Opcodes.H_INVOKESTATIC, helper, "make", d.substring(0, d.length() - 1) + self, false);
                        default -> new Handle(Opcodes.H_INVOKESTATIC, helper, h.getName(), "(" + self + d.substring(1), false);
                    };
                }
                super.visitInvokeDynamicInsn(name, desc, boot, a);
            }

            @Override public void visitMaxs(int stack, int locals) { super.visitMaxs(made ? stack + 2 : stack, locals); }
        };
    }

    /**
     * build use: Rename list.txt scrambled.jar --table table.txt out.jar [names.txt]   writes the renamed classes, and the names used.
     * check use: Rename list.txt scrambled.jar named.jar  compares the result with another tool's (members by class).
     */
    public static void main(String[] a) throws Exception {
        long t = System.nanoTime();
        if (a.length >= 5) {
            Rename r = new Rename(java.nio.file.Files.readAllLines(java.nio.file.Path.of(a[0])), java.nio.file.Files.readAllLines(java.nio.file.Path.of(a[3])));
            var named = r.apply(Jars.classes(java.nio.file.Path.of(a[1])));
            if (a.length > 5) java.nio.file.Files.write(java.nio.file.Path.of(a[5]), r.names());
            try (var z = new java.util.zip.ZipOutputStream(java.nio.file.Files.newOutputStream(java.nio.file.Path.of(a[4])))) {
                z.setLevel(1);
                for (var e : named.entrySet()) { z.putNextEntry(new java.util.zip.ZipEntry(e.getKey() + ".class")); z.write(e.getValue()); }
            }
            System.out.printf("renamed %d classes in %.1f s%n", named.size(), (System.nanoTime() - t) / 1e9);
            return;
        }
        Map<String, byte[]> game = Jars.classes(java.nio.file.Path.of(a[1]));
        Map<String, byte[]> mine = new Rename(java.nio.file.Files.readAllLines(java.nio.file.Path.of(a[0]))).apply(game);
        System.out.printf("renamed %d classes in %.1f s%n", mine.size(), (System.nanoTime() - t) / 1e9);
        Map<String, byte[]> other = Jars.classes(java.nio.file.Path.of(a[2]));
        int bad = 0;
        for (var e : other.entrySet()) {
            byte[] m = mine.remove(e.getKey());
            String x = m == null ? "missing" : outline(m), y = outline(e.getValue());
            if (!x.equals(y) && bad++ < 8) {
                List<String> l1 = List.of(x.split("\n")), l2 = List.of(y.split("\n"));
                System.out.println(e.getKey() + "\n   mine only: " + l1.stream().filter(s -> !l2.contains(s)).limit(4).toList() + "\n   theirs only: " + l2.stream().filter(s -> !l1.contains(s)).limit(4).toList());
            }
        }
        System.out.println(bad + " classes differ, " + mine.size() + " only in mine");
    }

    /** Every declaration and every instruction that names something. */
    private static String outline(byte[] b) {
        TreeSet<String> s = new TreeSet<>();
        new ClassReader(b).accept(new ClassVisitor(Opcodes.ASM9) {
            @Override public FieldVisitor visitField(int x, String n, String d, String g, Object v) { s.add("f " + n + " " + d + " " + g); return null; }
            @Override public MethodVisitor visitMethod(int x, String n, String d, String g, String[] ex) {
                s.add("m " + n + " " + d + " " + g);
                return new MethodVisitor(Opcodes.ASM9) {
                    @Override public void visitFieldInsn(int o, String w, String fn, String fd) { s.add(n + d + " uses " + w + "." + fn + " " + fd); }
                    @Override public void visitMethodInsn(int o, String w, String mn, String md, boolean i) { s.add(n + d + " calls " + w + "." + mn + md); }
                    @Override public void visitInvokeDynamicInsn(String in, String id, Handle h, Object... as) { s.add(n + d + " makes " + in + id + (h.getName().equals("bootstrap") ? "" : Arrays.toString(as))); }
                    @Override public void visitTypeInsn(int o, String t) { s.add(n + d + " type " + t); }
                };
            }
        }, ClassReader.SKIP_FRAMES | ClassReader.SKIP_DEBUG);
        return String.join("\n", s);
    }
}
