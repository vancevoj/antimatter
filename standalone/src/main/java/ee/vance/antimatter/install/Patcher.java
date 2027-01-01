package ee.vance.antimatter.install;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.launch.MixinBootstrap;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.Mixins;
import org.spongepowered.asm.mixin.transformer.IMixinTransformer;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.*;

/**
 * Applies Antimatter's patches to the player's own copy of Minecraft and writes the finished game jar next to it. This
 * runs once per version and settings change on the player's PC; the game then starts like plain Minecraft, with no mod
 * loader and nothing left to patch.
 */
public final class Patcher {
    private Patcher() {
    }

    /** --out game.jar --add antimatter.jar [--names list.txt] minecraft.jar... */
    public static void main(String[] a) throws Exception {
        long t0 = System.nanoTime();
        BakeMixin.prepare();
        Path out = null, names = null;
        List<Path> add = new ArrayList<>(), minecraft = new ArrayList<>();
        for (int i = 0; i < a.length; i++) {
            switch (a[i]) {
                case "--out" -> out = Path.of(a[++i]);
                case "--add" -> add.add(Path.of(a[++i]));
                case "--names" -> names = Path.of(a[++i]);
                default -> minecraft.add(Path.of(a[i]));
            }
        }
        Augment prepare = new Augment(lines("/antimatter-rules.txt"));
        Packed game = new Packed(minecraft);
        Map<String, byte[]> files = new LinkedHashMap<>(), added = new LinkedHashMap<>(4096);
        for (Path p : add) Jars.read(p, added, files);
        added.keySet().removeIf(n -> n.startsWith("ee/vance/antimatter/install/"));
        if (Rename.needed(game.names())) {
            if (names == null) throw new IllegalArgumentException("this Minecraft needs Mojang's list of names");
            game.replace(new Rename(Files.readAllLines(names), lines("/antimatter-names.txt")).apply(game.all()));
        }
        // Classes of the game this edition brings itself (own writing) take the place of the version's.
        for (var it = added.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            if (!e.getKey().startsWith("com/mojang/") && !e.getKey().startsWith("net/minecraft/")) continue;
            game.put(e.getKey(), e.getValue());
            it.remove();
        }
        int prepared = 0;
        for (String n : List.copyOf(game.names())) {
            byte[] b = prepare.wants(n) ? prepare.apply(n, game.get(n)) : null;
            if (b != null) {
                game.put(n, b);
                prepared++;
            }
        }
        ClassLoader own = Patcher.class.getClassLoader();
        PatchService.source = name -> {
            byte[] b = game.get(name);
            if (b != null) return b;
            try (InputStream in = own.getResourceAsStream(name + ".class")) {
                return in == null ? null : in.readAllBytes();
            } catch (java.io.IOException e) {
                return null;
            }
        };
        MixinBootstrap.init();
        MixinEnvironment.getDefaultEnvironment().setSide(MixinEnvironment.Side.CLIENT);
        IMixinTransformer mixin = PatchService.factory.createTransformer();
        com.llamalad7.mixinextras.MixinExtrasBootstrap.init();
        Mixins.addConfiguration("antimatter-plain.mixins.json");
        Mixins.addConfiguration("antimatter.mixins.json");
        for (var e : files.entrySet()) {
            if (!e.getKey().startsWith("antimatter-addons/")) continue;
            Properties addOn = new Properties();
            addOn.load(new java.io.ByteArrayInputStream(e.getValue()));
            for (String config : addOn.getProperty("mixins").split(",")) Mixins.addConfiguration(config);
        }
        var phase = MixinEnvironment.class.getDeclaredMethod("gotoPhase", MixinEnvironment.Phase.class);
        phase.setAccessible(true);
        phase.invoke(null, MixinEnvironment.Phase.INIT);
        phase.invoke(null, MixinEnvironment.Phase.DEFAULT);
        MixinEnvironment env = MixinEnvironment.getCurrentEnvironment();

        Set<String> made = new LinkedHashSet<>();
        Map<String, byte[]> done = new TreeMap<>();
        // Mixin chooses its patches at the first class it is shown. From then on it only changes the classes they name and,
        // when a patch brings inner classes, the outermost class around those; showing it the thousands of others costs seconds.
        Map<String, List<String>> patches = null;
        Set<String> around = new HashSet<>();
        for (String name : game.names()) {
            if (patches != null && !around.contains(outermost(name))) continue;
            String dotted = name.replace('/', '.');
            byte[] was = game.get(name), b = mixin.transformClassBytes(dotted, dotted, was);
            if (b != was) done.put(name, b);
            if (patches == null) for (String n : (patches = patches(game.names())).keySet()) around.add(outermost(n));
        }
        // Antimatter's own classes. Mixin finishes its accessor interfaces; the patch classes themselves are used up.
        int kept = 0;
        for (var e : added.entrySet()) {
            byte[] b = e.getValue();
            if (e.getKey().startsWith("ee/vance/") && e.getKey().contains("/mixin/")) {
                org.objectweb.asm.tree.ClassNode n = new org.objectweb.asm.tree.ClassNode();
                new ClassReader(b).accept(n, ClassReader.SKIP_CODE);
                boolean patch = n.invisibleAnnotations != null && n.invisibleAnnotations.stream().anyMatch(x -> x.desc.equals("Lorg/spongepowered/asm/mixin/Mixin;"));
                if (patch && (n.access & Opcodes.ACC_INTERFACE) == 0) continue;
                if (patch) {
                    String dotted = e.getKey().replace('/', '.');
                    try {
                        b = mixin.transformClassBytes(dotted, dotted, b);
                    } catch (org.spongepowered.asm.mixin.transformer.throwables.IllegalClassLoadError unused) {
                        continue; // its feature is switched off, so nothing asks for it
                    }
                }
            }
            done.put(e.getKey(), b);
            kept++;
        }
        // Holders MixinExtras wrote for shared local variables: it only keeps them in this program, so take them over.
        for (var e : com.llamalad7.mixinextras.utils.ClassGenUtils.getDefinitions().entrySet()) {
            String n = e.getKey().replace('.', '/');
            if (made.add(n)) done.put(n, e.getValue());
        }
        // Classes Mixin makes up on demand (argument holders, copies of a patch's inner classes): whatever the changed
        // classes and those made classes refer to and nobody has.
        Deque<byte[]> look = new ArrayDeque<>(done.values());
        while (!look.isEmpty()) {
            for (String ref : references(look.poll())) {
                if (game.names().contains(ref) || made.contains(ref) || done.containsKey(ref) || own.getResource(ref + ".class") != null) continue;
                byte[] b = mixin.generateClass(env, ref.replace('/', '.'));
                if (b != null && made.add(ref)) {
                    done.put(ref, b);
                    look.add(b);
                }
            }
        }
        Verdicts.write(files, patches, done.get("net/minecraft/client/renderer/LevelRenderer"));
        Path tmp = out.resolveSibling(out.getFileName() + ".part");
        done.forEach(game::put);
        try (OutputStream os = new java.io.BufferedOutputStream(Files.newOutputStream(tmp), 1 << 20)) {
            game.write(os, files);
        }
        int all = game.names().size();
        game.close();
        for (int i = 0; ; i++) {
            try {
                Files.move(tmp, out, StandardCopyOption.REPLACE_EXISTING);
                break;
            } catch (java.nio.file.FileSystemException held) { // a virus scanner on Windows looks at a new jar first
                if (i == 25) throw held;
                Thread.sleep(200);
            }
        }
        System.out.printf("Prepared %d and patched %d of Minecraft's %d classes (%d made) in %.1f s%n", prepared, done.size() - made.size() - kept, all - made.size() - kept, made.size(), (System.nanoTime() - t0) / 1e9);
    }

    /** The lines of one of the edition's own text files, none when it has no such file. */
    private static List<String> lines(String resource) throws java.io.IOException {
        try (InputStream in = Patcher.class.getResourceAsStream(resource)) {
            return in == null ? List.of() : new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).lines().toList();
        }
    }

    private static String outermost(String name) {
        int i = name.indexOf('$', name.lastIndexOf('/') + 2);
        return i < 0 ? name : name.substring(0, i);
    }

    /** Every patch Mixin registered for a class (its own list of applied ones is often empty). It knows the class then: nothing is read for this. */
    private static Map<String, List<String>> patches(Collection<String> classes) throws ReflectiveOperationException {
        var field = org.spongepowered.asm.mixin.transformer.ClassInfo.class.getDeclaredField("mixins");
        field.setAccessible(true);
        Map<String, List<String>> out = new TreeMap<>();
        var cache = org.spongepowered.asm.mixin.transformer.ClassInfo.class.getDeclaredField("cache");
        cache.setAccessible(true);
        for (var known : ((Map<?, ?>) cache.get(null)).entrySet()) {
            String name = (String) known.getKey();
            var info = (org.spongepowered.asm.mixin.transformer.ClassInfo) known.getValue();
            if (info == null || !classes.contains(name)) continue;
            List<String> list = new ArrayList<>();
            for (Object m : (Set<?>) field.get(info)) if (m instanceof org.spongepowered.asm.mixin.extensibility.IMixinInfo i) list.add(i.getClassName());
            Collections.sort(list);
            if (!list.isEmpty()) out.put(name, list);
        }
        return out;
    }

    private static Set<String> references(byte[] b) {
        ClassReader r = new ClassReader(b);
        Set<String> out = new HashSet<>();
        char[] buf = new char[r.getMaxStringLength()];
        for (int i = 1; i < r.getItemCount(); i++) {
            int at = r.getItem(i);
            if (at > 0 && r.readByte(at - 1) == 7) {
                String n = r.readUTF8(at, buf);
                if (n != null && !n.startsWith("[")) out.add(n);
            }
        }
        return out;
    }
}
